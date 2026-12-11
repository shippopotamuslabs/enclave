// JNI bridge for llama.cpp Android integration
// Provides thin JNI layer to expose llama.cpp functionality to Kotlin

#include <jni.h>
#include <string>
#include <memory>
#include <atomic>
#include <mutex>
#include <optional>
#include <vector>
#include <algorithm>
#include <cstdlib>
#include <cstring>
#include <chrono>
#include <unistd.h>
#include <android/log.h>
#include <fstream>

#include "token_processor.hpp"
#include "chat.h"
#include "llama.h"
#include "ggml.h"
#include "mtmd.h"
#include "mtmd-helper.h"

// ============================================================
// Native CPU detection and thread affinity
// Detects performance cores and pins llama.cpp threads to them
// ============================================================

struct CoreInfo {
    int id;
    long maxFreqKHz;
};

static constexpr int kMaxHeterogeneousThreads = 4;
static constexpr int kMaxHomogeneousThreads = 8;
static constexpr float kHomogeneousFreqFraction = 0.05f;
static constexpr float kPerformanceCoreFreqFraction = 0.80f;

struct CpuTopologyInfo {
    std::vector<int> affinity_core_ids;
    bool homogeneous = false;
    bool detected = false;
};

// Probe all online CPUs via cpuinfo_max_freq; sorted highest frequency first.
static std::vector<CoreInfo> detectAllCores() {
    std::vector<CoreInfo> cores;

    int cpu_count = (int) sysconf(_SC_NPROCESSORS_ONLN);
    if (cpu_count <= 0) {
        cpu_count = 8;
    }

    for (int i = 0; i < cpu_count; i++) {
        std::string path = "/sys/devices/system/cpu/cpu" + std::to_string(i) + "/cpufreq/cpuinfo_max_freq";
        std::ifstream f(path);
        if (!f.is_open()) {
            continue;
        }

        long freq = 0;
        f >> freq;
        if (freq > 0) {
            cores.push_back({ i, freq });
            __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Core %d: max freq = %ld kHz", i, freq);
        }
    }

    std::sort(cores.begin(), cores.end(),
        [](const CoreInfo & a, const CoreInfo & b) {
            return a.maxFreqKHz > b.maxFreqKHz;
        });

    return cores;
}

static CpuTopologyInfo detectCpuTopology() {
    CpuTopologyInfo topo;
    const auto cores = detectAllCores();
    if (cores.empty()) {
        __android_log_print(ANDROID_LOG_WARN, "llama-jni", "CPU detection: no cores found, using defaults");
        return topo;
    }

    const long top_freq = cores.front().maxFreqKHz;
    const long min_freq = cores.back().maxFreqKHz;
    topo.homogeneous = top_freq > 0 &&
        (top_freq - min_freq) <= (long) (top_freq * kHomogeneousFreqFraction);
    topo.detected = true;

    if (topo.homogeneous) {
        topo.affinity_core_ids.reserve(cores.size());
        for (const auto & core : cores) {
            topo.affinity_core_ids.push_back(core.id);
        }
        __android_log_print(ANDROID_LOG_INFO, "llama-jni",
            "CPU topology: homogeneous (%zu cores, freq spread <= %.0f%%)",
            topo.affinity_core_ids.size(), kHomogeneousFreqFraction * 100.0f);
    } else {
        for (const auto & core : cores) {
            if ((float) core.maxFreqKHz >= top_freq * kPerformanceCoreFreqFraction) {
                topo.affinity_core_ids.push_back(core.id);
            }
        }
        __android_log_print(ANDROID_LOG_INFO, "llama-jni",
            "CPU topology: heterogeneous (%zu performance cores of %zu)",
            topo.affinity_core_ids.size(), cores.size());
    }

    for (size_t i = 0; i < topo.affinity_core_ids.size(); i++) {
        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "  affinity core[%zu] = CPU%d",
            i, topo.affinity_core_ids[i]);
    }

    return topo;
}

struct InferenceThreadConfig {
    int batch_threads = 1;
    int decode_threads = 1;
};

static int resolveBatchThreadCount(const CpuTopologyInfo & topo) {
    if (topo.detected && !topo.affinity_core_ids.empty()) {
        const int max_threads = topo.homogeneous ? kMaxHomogeneousThreads : kMaxHeterogeneousThreads;
        return std::max(1, std::min((int) topo.affinity_core_ids.size(), max_threads));
    }

    int cpu_count = (int) sysconf(_SC_NPROCESSORS_ONLN);
    if (cpu_count <= 0) {
        cpu_count = 4;
    }
    return std::max(1, std::min(cpu_count, kMaxHeterogeneousThreads));
}

// Prefill benefits from all performance cores; decode stays lighter to reduce contention.
static InferenceThreadConfig resolveInferenceThreadConfig(const CpuTopologyInfo & topo) {
    const int batch_threads = resolveBatchThreadCount(topo);
    int decode_threads = batch_threads;

    if (topo.homogeneous) {
        decode_threads = std::max(2, batch_threads / 2);
    } else if (batch_threads > 2) {
        decode_threads = batch_threads - 1;
    }

    decode_threads = std::max(1, std::min(decode_threads, batch_threads));
    return { batch_threads, decode_threads };
}

static void applyCoreMask(
        struct ggml_threadpool_params & tpp,
        const CpuTopologyInfo & topo) {
    if (!topo.detected || topo.affinity_core_ids.empty()) {
        return;
    }

    memset(tpp.cpumask, 0, sizeof(tpp.cpumask));
    for (const int core_id : topo.affinity_core_ids) {
        if (core_id >= 0 && core_id < GGML_MAX_N_THREADS) {
            tpp.cpumask[core_id] = true;
        }
    }
    // Pin one thread per core on big.LITTLE; let the scheduler balance on uniform clusters.
    tpp.strict_cpu = !topo.homogeneous;
}

// Global threadpool for llama.cpp
static ggml_threadpool_t g_threadpool = nullptr;
static ggml_threadpool_t g_threadpool_batch = nullptr;

static void initThreadpool(int decode_threads, int batch_threads, const CpuTopologyInfo & topo) {
    if (g_threadpool) {
        ggml_threadpool_free(g_threadpool);
        g_threadpool = nullptr;
    }
    if (g_threadpool_batch) {
        ggml_threadpool_free(g_threadpool_batch);
        g_threadpool_batch = nullptr;
    }

    int actual_decode_threads = decode_threads;
    int actual_batch_threads = batch_threads;
    if (topo.detected && !topo.affinity_core_ids.empty()) {
        const int core_limit = (int) topo.affinity_core_ids.size();
        actual_decode_threads = std::min(actual_decode_threads, core_limit);
        actual_batch_threads = std::min(actual_batch_threads, core_limit);
    }
    actual_decode_threads = std::max(actual_decode_threads, 1);
    actual_batch_threads = std::max(actual_batch_threads, 1);

    struct ggml_threadpool_params decode_tpp = ggml_threadpool_params_default(actual_decode_threads);
    applyCoreMask(decode_tpp, topo);

    struct ggml_threadpool_params batch_tpp = ggml_threadpool_params_default(actual_batch_threads);
    applyCoreMask(batch_tpp, topo);

    g_threadpool = ggml_threadpool_new(&decode_tpp);
    g_threadpool_batch = ggml_threadpool_new(&batch_tpp);
}

// Clean up threadpools
static void cleanupThreadpool() {
    if (g_threadpool) {
        ggml_threadpool_free(g_threadpool);
        g_threadpool = nullptr;
    }
    if (g_threadpool_batch) {
        ggml_threadpool_free(g_threadpool_batch);
        g_threadpool_batch = nullptr;
    }
}

// Forward declarations of common helper functions (from common.h)
static inline void llama_batch_clear(struct llama_batch & batch) {
    batch.n_tokens = 0;
}

static inline void llama_batch_add(
        struct llama_batch & batch,
        llama_token id,
        llama_pos pos,
        const std::vector<llama_seq_id> & seq_ids,
        bool logits) {
    batch.token   [batch.n_tokens] = id;
    batch.pos     [batch.n_tokens] = pos;
    batch.n_seq_id[batch.n_tokens] = seq_ids.size();
    for (size_t i = 0; i < seq_ids.size(); ++i) {
        batch.seq_id[batch.n_tokens][i] = seq_ids[i];
    }
    batch.logits  [batch.n_tokens] = logits;
    batch.n_tokens++;
}

// Global state for the llama context - using raw pointers since llama_model/llama_context are opaque
static llama_model* g_model = nullptr;
static llama_context* g_ctx = nullptr;
static llama_sampler* g_sampler = nullptr;
static llama_batch* g_batch = nullptr;  // Points to s_batch
static llama_batch s_batch;  // The actual static batch - needs to be at file scope for unload to access
static mtmd_context* g_mtmd = nullptr;
static std::atomic<bool> g_generating(false);
static std::mutex g_mutex;

static bool g_in_thinking_phase = false;
static std::vector<llama_token> g_history_tokens; // Current tokens in KV cache
static std::vector<llama_pos> g_history_positions; // Actual KV positions for each tracked token
static llama_pos g_last_eval_pos = 0; // Next writable KV position for sequence 0
static int g_think_token_count = 0;
static bool g_last_prompt_was_multimodal = false;
static int g_last_prefix_reused_tokens = 0;

// Helper to get vocab from model (must be after g_model declaration)
static inline const llama_vocab* get_model_vocab() {
    return llama_model_get_vocab(g_model);
}

static inline void clear_history_tracking() {
    g_history_tokens.clear();
    g_history_positions.clear();
    g_last_eval_pos = 0;
}

static inline llama_pos sync_last_eval_pos_from_memory() {
    if (!g_ctx) {
        g_last_eval_pos = 0;
        return g_last_eval_pos;
    }

    llama_memory_t mem = llama_get_memory(g_ctx);
    if (!mem) {
        g_last_eval_pos = 0;
        return g_last_eval_pos;
    }

    const llama_pos pos_max = llama_memory_seq_pos_max(mem, 0);
    g_last_eval_pos = pos_max >= 0 ? pos_max + 1 : 0;
    return g_last_eval_pos;
}

static inline void clear_kv_cache_and_tracking() {
    if (g_ctx) {
        llama_memory_clear(llama_get_memory(g_ctx), true);
    }
    clear_history_tracking();
}

static inline size_t first_history_index_for_pos(llama_pos pos) {
    for (size_t i = 0; i < g_history_positions.size(); ++i) {
        if (g_history_positions[i] >= pos) {
            return i;
        }
    }
    return g_history_positions.size();
}

static inline llama_pos compute_prompt_eval_start_pos(
        size_t rebuild_from,
        const std::vector<llama_pos> & positions,
        bool reeval_at_same_pos) {
    if (rebuild_from == 0 || positions.empty()) {
        return 0;
    }

    if (reeval_at_same_pos && rebuild_from < positions.size()) {
        return positions[rebuild_from];
    }

    return positions[rebuild_from - 1] + 1;
}

static inline bool reconcile_kv_suffix(llama_pos expected_next_pos) {
    if (!g_ctx) {
        return false;
    }

    sync_last_eval_pos_from_memory();
    if (g_last_eval_pos == expected_next_pos) {
        return true;
    }

    if (g_last_eval_pos > expected_next_pos) {
        __android_log_print(
            ANDROID_LOG_WARN,
            "llama-jni",
            "KV suffix stale after trim: memory=%d expected=%d — trimming suffix",
            (int) g_last_eval_pos,
            (int) expected_next_pos);
        llama_memory_seq_rm(llama_get_memory(g_ctx), 0, expected_next_pos, -1);
        sync_last_eval_pos_from_memory();
    }

    if (g_last_eval_pos == expected_next_pos) {
        return true;
    }

    __android_log_print(
        ANDROID_LOG_WARN,
        "llama-jni",
        "KV position mismatch after trim: memory=%d expected=%d",
        (int) g_last_eval_pos,
        (int) expected_next_pos);
    return false;
}

static inline size_t trim_history_from_pos(llama_pos trim_pos) {
    if (!g_ctx) {
        clear_history_tracking();
        return 0;
    }

    const bool removed = llama_memory_seq_rm(llama_get_memory(g_ctx), 0, trim_pos, -1);
    if (!removed) {
        __android_log_print(
            ANDROID_LOG_WARN,
            "llama-jni",
            "KV trim from pos %d failed — suffix may be inconsistent",
            (int) trim_pos);
    }

    const size_t trim_index = first_history_index_for_pos(trim_pos);
    if (trim_index < g_history_tokens.size()) {
        g_history_tokens.resize(trim_index);
        g_history_positions.resize(trim_index);
    }

    sync_last_eval_pos_from_memory();
    return trim_index;
}

// Callback interface
static jobject g_callback = nullptr;

struct JniCallbackScope {
    JNIEnv * env;
    bool active = true;

    explicit JniCallbackScope(JNIEnv * e) : env(e) {}

    ~JniCallbackScope() {
        if (active && g_callback) {
            env->DeleteGlobalRef(g_callback);
            g_callback = nullptr;
        }
    }

    void release() {
        active = false;
    }
};

static bool tokenizePrompt(
        const char * prompt,
        size_t prompt_len,
        std::vector<llama_token> & tokens) {
    const llama_vocab * vocab = get_model_vocab();
    int32_t required = llama_tokenize(vocab, prompt, (int32_t) prompt_len, nullptr, 0, false, true);
    if (required == 0) {
        return false;
    }
    if (required < 0) {
        required = -required;
    }

    tokens.resize(required);
    const int32_t tokenized = llama_tokenize(
        vocab,
        prompt,
        (int32_t) prompt_len,
        tokens.data(),
        required,
        false,
        true);
    return tokenized > 0;
}

extern "C" {

// Initialize llama backend once
static bool g_initialized = false;

// Helper to convert JNI string to std::string
static std::string jstringToString(JNIEnv* env, jstring jstr) {
    if (!jstr) return "";
    const char* chars = env->GetStringUTFChars(jstr, nullptr);
    std::string str(chars);
    env->ReleaseStringUTFChars(jstr, chars);
    return str;
}

// Fallback prompt builder when no chat template is available
static std::string buildRawPrompt(const std::vector<llama_chat_message>& messages) {
    std::string prompt;
    for (const auto& msg : messages) {
        prompt += std::string(msg.role) + ": " + std::string(msg.content) + "\n";
    }
    prompt += "ASSISTANT:";
    return prompt;
}

// Helper to get callback method
static jmethodID getCallbackMethod(JNIEnv* env, jobject callback, const char* name, const char* sig) {
    jclass cls = env->GetObjectClass(callback);
    return env->GetMethodID(cls, name, sig);
}

JNIEXPORT jboolean JNICALL
Java_com_browntowndev_enclave_core_infrastructure_inference_llama_JniLlamaEngine_nativeLoadModel(
    JNIEnv* env,
    jobject /* this */,
    jstring modelPath,
    jstring mmprojPath,
    jint contextSize,
    jint batchSize
) {
    if (!g_initialized) {
        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Initializing llama CPU backend");
        llama_backend_init();
        g_initialized = true;
    }

    std::lock_guard<std::mutex> lock(g_mutex);

    // Unload existing model if any
    if (g_ctx) {
        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Unloading existing context");
        llama_free(g_ctx);
        g_ctx = nullptr;
    }
    if (g_mtmd) {
        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Unloading existing multimodal projector");
        mtmd_free(g_mtmd);
        g_mtmd = nullptr;
    }
    if (g_model) {
        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Unloading existing model");
        llama_model_free(g_model);
        g_model = nullptr;
    }

    std::string path = jstringToString(env, modelPath);
    std::string mmproj_path = jstringToString(env, mmprojPath);

    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Loading model: %s", path.c_str());
    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Model path: %s", path.c_str());
    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Requested contextSize: %d", contextSize);
    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Requested batchSize: %d", batchSize);

    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0;
    mparams.use_mmap = false;  // Disable mmap for mobile

    auto load_start = std::chrono::high_resolution_clock::now();

    g_model = llama_model_load_from_file(path.c_str(), mparams);
    if (!g_model) {
        __android_log_print(ANDROID_LOG_ERROR, "llama-jni", "FAILED to load model from: %s", path.c_str());
        return JNI_FALSE;
    }

    auto load_end = std::chrono::high_resolution_clock::now();
    double load_ms = std::chrono::duration<double, std::milli>(load_end - load_start).count();

    const int32_t n_vocab = llama_vocab_n_tokens(get_model_vocab());

    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "CPU load: %.2f ms, Vocab: %d", load_ms, n_vocab);

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = contextSize;

    const auto cpu_topo = detectCpuTopology();
    const auto thread_config = resolveInferenceThreadConfig(cpu_topo);
    cparams.n_threads = thread_config.decode_threads;
    cparams.n_threads_batch = thread_config.batch_threads;

    // Use batch size from config parameter
    int actualBatchSize = (batchSize > 0) ? batchSize : 512;
    cparams.n_batch = actualBatchSize;
    cparams.n_ubatch = actualBatchSize;

    cparams.offload_kqv = false;
    cparams.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_DISABLED;
    cparams.kv_unified = true;

    __android_log_print(ANDROID_LOG_INFO, "llama-jni",
        "FINAL params: n_ctx=%d, n_batch=%d, n_ubatch=%d, n_threads=%d, n_threads_batch=%d, homogeneous=%d",
        cparams.n_ctx, cparams.n_batch, cparams.n_ubatch, cparams.n_threads, cparams.n_threads_batch,
        cpu_topo.homogeneous ? 1 : 0);

    initThreadpool(thread_config.decode_threads, thread_config.batch_threads, cpu_topo);

    // Create context
    g_ctx = llama_init_from_model(g_model, cparams);
    if (!g_ctx) {
        __android_log_print(ANDROID_LOG_ERROR, "llama-jni", "FAILED to create context");
        llama_model_free(g_model);
        g_model = nullptr;
        cleanupThreadpool();
        return JNI_FALSE;
    }

    // Attach threadpool to context
    if (g_threadpool && g_threadpool_batch) {
        llama_attach_threadpool(g_ctx, g_threadpool, g_threadpool_batch);
    }

    if (!mmproj_path.empty()) {
        mtmd_context_params mtmd_params = mtmd_context_params_default();
        mtmd_params.use_gpu = false;
        mtmd_params.n_threads = thread_config.batch_threads;
        mtmd_params.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_DISABLED;

        g_mtmd = mtmd_init_from_file(mmproj_path.c_str(), g_model, mtmd_params);
        if (!g_mtmd) {
            __android_log_print(ANDROID_LOG_ERROR, "llama-jni", "FAILED to load multimodal projector from: %s", mmproj_path.c_str());
            llama_detach_threadpool(g_ctx);
            llama_free(g_ctx);
            g_ctx = nullptr;
            llama_model_free(g_model);
            g_model = nullptr;
            cleanupThreadpool();
            return JNI_FALSE;
        }
    }

    // Create reusable batch (like official example)
    // Note: llama_batch_init returns llama_batch, not pointer
    // CRITICAL: If batch was previously used, free it first to avoid memory issues
    // (This handles the case where we're reloading a model after unload)
    if (s_batch.token != nullptr) {
        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Freeing previous batch before reinit, was n_tokens=%d", s_batch.n_tokens);
        llama_batch_free(s_batch);
        // Reset to zero state
        s_batch = {};
    }
    // Initialize batch with capacity matching n_batch for stability
    // This avoids mismatch between batch capacity and n_batch
    // Note: Large prompts are now chunked automatically in nativeStartCompletion
    s_batch = llama_batch_init(actualBatchSize, 0, 1);
    g_batch = &s_batch;
    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Created reusable batch, n_tokens=%d, token=%p, logits=%p",
        s_batch.n_tokens, (void*)s_batch.token, (void*)s_batch.logits);

    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "=== CONTEXT CREATED SUCCESSFULLY ===");
    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "==========================");

    clear_history_tracking();
    g_last_prompt_was_multimodal = false;

    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_browntowndev_enclave_core_infrastructure_inference_llama_JniLlamaEngine_nativeUnloadModel(
    JNIEnv* env,
    jobject /* this */
) {
    std::lock_guard<std::mutex> lock(g_mutex);

    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "=== UNLOAD MODEL START ===");

    // Stop any ongoing generation first
    if (g_generating.exchange(false)) {
        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Stopping generation before unload");
    }

    // CRITICAL: Clean up callback BEFORE freeing model/context
    // The callback holds a GlobalRef to the Kotlin callback object
    // If we free the model first, we may have dangling references
    if (g_callback) {
        env->DeleteGlobalRef(g_callback);
        g_callback = nullptr;
        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Cleaned up callback reference");
    }

    if (g_sampler) {
        llama_sampler_free(g_sampler);
        g_sampler = nullptr;
    }

    if (g_mtmd) {
        mtmd_free(g_mtmd);
        g_mtmd = nullptr;
    }

    // Detach and cleanup threadpool with CPU affinity
    if (g_ctx) {
        llama_detach_threadpool(g_ctx);
    }
    cleanupThreadpool();
    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Threadpool cleaned up");

    // Batch cleanup: only call llama_batch_free, do NOT delete the pointer
    // because g_batch points to a static variable (s_batch)
    if (g_batch) {
        llama_batch_free(*g_batch);
        g_batch = nullptr;
        // CRITICAL: Also reset s_batch to prevent double-free on next load
        s_batch = {};
        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Batch freed and static s_batch reset");
    }

    if (g_ctx) {
        llama_free(g_ctx);
        g_ctx = nullptr;
    }

    if (g_model) {
        llama_model_free(g_model);
        g_model = nullptr;
    }

    clear_history_tracking();
    g_last_prompt_was_multimodal = false;

    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Model and context unloaded");
}

JNIEXPORT void JNICALL
Java_com_browntowndev_enclave_core_infrastructure_inference_llama_JniLlamaEngine_nativeClearKvCache(
    JNIEnv* env,
    jobject /* this */
) {
    std::lock_guard<std::mutex> lock(g_mutex);

    // Clear the KV cache memory
    if (g_ctx) {
        clear_kv_cache_and_tracking();
        g_last_prompt_was_multimodal = false;
        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "KV cache and history cleared");
    }

    // Reset the sampler to clear any accumulated state (penalties, etc.)
    if (g_sampler) {
        llama_sampler_reset(g_sampler);
        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Sampler reset");
    }
}

JNIEXPORT void JNICALL
Java_com_browntowndev_enclave_core_infrastructure_inference_llama_JniLlamaEngine_nativeStartCompletion(
    JNIEnv* env,
    jobject /* this */,
    jobjectArray roles,  // Array of role strings
    jobjectArray contents,  // Array of content strings
    jobjectArray imagePaths,  // Array of image paths for multimodal prompts
    jfloat temperature,
    jint topK,
    jfloat topP,
    jfloat minP,
    jint maxTokens,
    jfloat repeatPenalty,
    jfloat penaltyFreq,
    jfloat penaltyPresent,
    jint reasoningBudget,
    jboolean continuation,
    jint prevMessageCount,
    jobject callback
) {
    // Hold the same mutex as load/unload/clear so the model, context, sampler and
    // batch cannot be freed underneath the generation loop. Stopping is done via
    // the g_generating atomic, which is checked every token, so nativeStopCompletion
    // does not need (and must not take) this lock.
    std::lock_guard<std::mutex> lock(g_mutex);

    if (!g_model) {
        g_generating = false;
        env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), "Model not loaded");
        return;
    }

    g_callback = env->NewGlobalRef(callback);
    JniCallbackScope callback_scope(env);

    std::vector<std::string> image_paths;
    if (imagePaths) {
        const jsize num_images = env->GetArrayLength(imagePaths);
        image_paths.reserve(num_images);
        for (jsize i = 0; i < num_images; ++i) {
            jstring imagePath = (jstring) env->GetObjectArrayElement(imagePaths, i);
            image_paths.push_back(jstringToString(env, imagePath));
            env->DeleteLocalRef(imagePath);
        }
    }

    if (!image_paths.empty()) {
        if (image_paths.size() > 1) {
            __android_log_print(ANDROID_LOG_WARN, "llama-jni", "Multimodal Llama CPP supports only 1 image per request. Ignoring extra images.");
            image_paths.resize(1);
        }
        if (!g_mtmd) {
            g_generating = false;
            env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), "Multimodal projector is not loaded for this GGUF model.");
            return;
        }
        if (!mtmd_support_vision(g_mtmd)) {
            g_generating = false;
            env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), "Loaded multimodal projector does not support vision input.");
            return;
        }
        if (g_last_prompt_was_multimodal) {
            clear_kv_cache_and_tracking();
            g_last_prompt_was_multimodal = false;
        }
    }

    // KV cache management moved after tokenization to enable prefix caching

    // Check if model has a vocabulary (required for tokenization)
    const int32_t n_vocab = llama_vocab_n_tokens(get_model_vocab());
    if (n_vocab <= 0) {
        g_generating = false;
        env->ThrowNew(env->FindClass("java/lang/IllegalStateException"),
            "Model does not have a vocabulary. This GGUF file may be quantized without a tokenizer. "
            "Please use a model file that includes the tokenizer or a different model format.");
        return;
    }

    // Parse chat messages from Java arrays (roles and contents)
    std::vector<llama_chat_message> chat_messages;
    jsize num_messages = env->GetArrayLength(roles);

    for (jsize i = 0; i < num_messages; i++) {
        jstring roleStr = (jstring)env->GetObjectArrayElement(roles, i);
        jstring contentStr = (jstring)env->GetObjectArrayElement(contents, i);

        std::string role = jstringToString(env, roleStr);
        std::string content = jstringToString(env, contentStr);

        // llama_chat_message takes ownership of the C strings
        char* roleCStr = new char[role.length() + 1];
        strcpy(roleCStr, role.c_str());
        char* contentCStr = new char[content.length() + 1];
        strcpy(contentCStr, content.c_str());

        chat_messages.push_back({roleCStr, contentCStr});

        env->DeleteLocalRef(roleStr);
        env->DeleteLocalRef(contentStr);
    }

    // Get chat template from model - llama.cpp reads from GGUF metadata automatically
    const char* tmpl_raw = llama_model_chat_template(g_model, nullptr);
    std::string promptStr;
    std::string prefixPromptStr;
    bool template_applied = false;
    bool prefix_template_applied = false;
    bool template_forced_thinking_open = false;
    std::string template_thinking_open_tag;

    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "=== CHAT TEMPLATE ===");
    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Template from GGUF: %s", tmpl_raw ? tmpl_raw : "(null)");

    // Prefer llama.cpp's Jinja-capable template path so arbitrary GGUF templates
    // use the model's actual special tokens.
    try {
        common_chat_templates_inputs template_inputs;
        template_inputs.add_generation_prompt = true;
        template_inputs.use_jinja = true;
        template_inputs.enable_thinking = reasoningBudget > 0;
        template_inputs.messages.reserve(chat_messages.size());
        for (const auto & msg : chat_messages) {
            common_chat_msg common_msg;
            common_msg.role = msg.role;
            common_msg.content = msg.content;
            template_inputs.messages.push_back(std::move(common_msg));
        }

        auto templates = common_chat_templates_init(g_model, "");
        const common_chat_params chat_params =
            common_chat_templates_apply(templates.get(), template_inputs);
        promptStr = chat_params.prompt;
        if (continuation &&
                image_paths.empty() &&
                prevMessageCount > 0 &&
                prevMessageCount < num_messages) {
            common_chat_templates_inputs prefix_inputs;
            prefix_inputs.add_generation_prompt = false;
            prefix_inputs.use_jinja = true;
            prefix_inputs.enable_thinking = reasoningBudget > 0;
            prefix_inputs.messages.assign(
                template_inputs.messages.begin(),
                template_inputs.messages.begin() + prevMessageCount);
            const common_chat_params prefix_params =
                common_chat_templates_apply(templates.get(), prefix_inputs);
            prefixPromptStr = prefix_params.prompt;
            prefix_template_applied = !prefixPromptStr.empty();
        }
        template_thinking_open_tag = std::string(trailing_thinking_open_tag(promptStr));
        template_forced_thinking_open =
            reasoningBudget > 0 && !template_thinking_open_tag.empty();
        template_applied = !promptStr.empty();
        if (template_applied) {
            __android_log_print(
                ANDROID_LOG_INFO,
                "llama-jni",
                "Jinja GGUF template applied successfully (%zu chars, reported_forced_open=%d, detected_forced_open=%d)",
                promptStr.size(),
                chat_params.thinking_forced_open ? 1 : 0,
                template_forced_thinking_open ? 1 : 0);
        }
    } catch (const std::exception & e) {
        __android_log_print(ANDROID_LOG_WARN, "llama-jni", "Jinja GGUF template apply failed: %s", e.what());
    }

    // Legacy fallback supports known templates without guessing model-specific tokens.
    if (!template_applied) {
        // Try well-known built-in templates that don't require Jinja parsing
        const char* fallback_names[] = {"chatml", "llama3", "llama2", "mistral-v1", "gemma", nullptr};

        for (int i = 0; fallback_names[i] != nullptr; ++i) {
            const char* name = fallback_names[i];
            const char* tmpl_fallback = llama_model_chat_template(g_model, name);

            if (tmpl_fallback && strlen(tmpl_fallback) > 10) {
                int32_t len = llama_chat_apply_template(tmpl_fallback, chat_messages.data(), chat_messages.size(), true, nullptr, 0);
                if (len > 0) {
                    promptStr.resize(len);
                    int32_t filled = llama_chat_apply_template(tmpl_fallback, chat_messages.data(), chat_messages.size(), true, promptStr.data(), len);
                    if (filled == len && filled > 0) {
                        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Fallback template '%s' applied (%d chars)", name, len);
                        template_applied = true;
                        break;
                    }
                }
            }
        }
    }

    template_thinking_open_tag = std::string(trailing_thinking_open_tag(promptStr));
    template_forced_thinking_open =
        reasoningBudget > 0 && !template_thinking_open_tag.empty();

    // Free chat message strings
    for (auto& msg : chat_messages) {
        delete[] msg.role;
        delete[] msg.content;
    }

    if (!template_applied) {
        g_generating = false;
        env->ThrowNew(env->FindClass("java/lang/IllegalStateException"),
            "Model chat template is unsupported; refusing to apply a model-specific manual fallback");
        return;
    }

    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Final prompt length: %zu chars", promptStr.size());

    if (g_sampler) {
        llama_sampler_free(g_sampler);
        g_sampler = nullptr;
    }
    g_sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());

    // Temperature: 0 means greedy decoding; only negative values fall back to default
    float temp = temperature >= 0.0f ? temperature : 0.7f;

    const bool tool_contract_turn =
        promptStr.find("<tool_call>") != std::string::npos ||
        promptStr.find("call:tool_name{") != std::string::npos;

    // Repeat penalties operate on raw logits, so they go first in the chain.
    // Tool envelopes repeat JSON punctuation heavily; penalties corrupt that syntax.
    float penalty_repeat = (repeatPenalty > 0) ? repeatPenalty : 1.10f;
    float penalty_freq = (penaltyFreq > 0.0f) ? penaltyFreq : 0.05f;
    float penalty_present = (penaltyPresent > 0.0f) ? penaltyPresent : 0.05f;
    int   penalty_last_n = 128;
    if (!tool_contract_turn) {
        llama_sampler_chain_add(g_sampler, llama_sampler_init_penalties(penalty_last_n, penalty_repeat, penalty_freq, penalty_present));
    }

    // Only add probabilistic samplers when using temperature > 0
    // For greedy (temp = 0), these add unnecessary overhead per token
    if (temp > 0.0f) {
        // Truncation samplers before temperature, matching llama.cpp's default order
        if (topK > 0) {
            llama_sampler_chain_add(g_sampler, llama_sampler_init_top_k(topK));
        }

        if (topP > 0) {
            llama_sampler_chain_add(g_sampler, llama_sampler_init_top_p(topP, 1));
        }

        llama_sampler_chain_add(g_sampler, llama_sampler_init_min_p(minP, 1));

        llama_sampler_chain_add(g_sampler, llama_sampler_init_temp(temp));
        llama_sampler_chain_add(g_sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    } else {
        llama_sampler_chain_add(g_sampler, llama_sampler_init_greedy());
    }

    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "=== SAMPLER CONFIGURED ===");
    if (tool_contract_turn) {
        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Penalties disabled for tool-contract turn");
    } else {
        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Penalties: repeat=%.2f, freq=%.2f, present=%.2f, last_n=%d", penalty_repeat, penalty_freq, penalty_present, penalty_last_n);
    }
    if (temp > 0.0f) {
        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Using probabilistic sampling: Top-K: %d | Top-P: %.2f | Min-P: %.2f | Temp: %.2f", topK, topP, minP, temp);
    } else {
        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Using GREEDY sampling (temp=0) - skipped top-k/p/min_p for performance");
    }
    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "===========================");

    g_generating = true;

    // Get context info
    const int32_t n_ctx = llama_n_ctx(g_ctx);

    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "=== STARTING COMPLETION ===");
    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Prompt length: %d chars", (int)promptStr.size());
    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Context size: %d", n_ctx);
    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Temperature: %.2f", temperature);
    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Top-K: %d", topK);
    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Top-P: %.2f", topP);
    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Max tokens: %d", maxTokens);
    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Repeat penalty: %.2f", repeatPenalty);

    // Check if context is valid
    if (!g_ctx || n_ctx == 0) {
        g_generating = false;
        env->ThrowNew(env->FindClass("java/lang/IllegalStateException"),
            "Invalid context: ctx is null or n_ctx=0");
        return;
    }

    int n_prompt_tokens = 0;
    std::vector<llama_token> tokens;
    g_last_prefix_reused_tokens = 0;

    // ============================================================
    // Prefix Caching Logic
    // ============================================================
    size_t rebuild_from = 0;
    int n_generated_tokens = 0;

    // Callback methods
    jmethodID onTokenMethod = getCallbackMethod(env, g_callback, "onToken", "(Ljava/lang/String;)V");
    jmethodID onCompleteMethod = getCallbackMethod(env, g_callback, "onComplete", "(III)V");
    jmethodID onErrorMethod = getCallbackMethod(env, g_callback, "onError", "(Ljava/lang/String;)V");

    if (image_paths.empty()) {
        bool delta_mode = false;
        const bool delta_requested =
            continuation &&
            prevMessageCount > 0 &&
            prevMessageCount < num_messages &&
            !g_history_tokens.empty() &&
            g_last_eval_pos > 0;

        if (delta_requested) {
            if (!prefix_template_applied ||
                    promptStr.compare(0, prefixPromptStr.size(), prefixPromptStr) != 0) {
                __android_log_print(
                    ANDROID_LOG_WARN,
                    "llama-jni",
                    "delta mode: rendered prefix mismatch, falling back to full rebuild");
                clear_kv_cache_and_tracking();
            } else {
                const std::string delta_str = promptStr.substr(prefixPromptStr.size());
                std::vector<llama_token> delta_tokens;
                if (!tokenizePrompt(delta_str.c_str(), delta_str.size(), delta_tokens)) {
                    __android_log_print(
                        ANDROID_LOG_WARN,
                        "llama-jni",
                        "delta mode: failed to tokenize delta, falling back to full rebuild");
                    clear_kv_cache_and_tracking();
                } else {
                    const llama_vocab * vocab = get_model_vocab();
                    if (!delta_tokens.empty() &&
                            delta_tokens.front() == g_history_tokens.back() &&
                            (llama_vocab_is_eog(vocab, delta_tokens.front()) ||
                                llama_vocab_is_control(vocab, delta_tokens.front()))) {
                        __android_log_print(
                            ANDROID_LOG_INFO,
                            "llama-jni",
                            "delta mode: removed duplicated control token at seam");
                        delta_tokens.erase(delta_tokens.begin());
                    }

                    const llama_pos delta_start_pos = g_last_eval_pos;
                    if (delta_tokens.empty()) {
                        __android_log_print(
                            ANDROID_LOG_WARN,
                            "llama-jni",
                            "delta mode: empty delta, falling back to full rebuild");
                        clear_kv_cache_and_tracking();
                    } else if (delta_start_pos + (llama_pos) delta_tokens.size() + maxTokens > n_ctx) {
                        __android_log_print(
                            ANDROID_LOG_WARN,
                            "llama-jni",
                            "delta mode: would overflow context, falling back to full rebuild");
                        clear_kv_cache_and_tracking();
                    } else {
                        const int n_batch = llama_n_batch(g_ctx);
                        int processed_tokens = 0;
                        bool decode_failed = false;
                        while (processed_tokens < (int) delta_tokens.size()) {
                            llama_batch_clear(*g_batch);
                            const int chunk_size =
                                std::min(n_batch, (int) delta_tokens.size() - processed_tokens);
                            for (int i = 0; i < chunk_size; ++i) {
                                const bool final_token =
                                    processed_tokens + i == (int) delta_tokens.size() - 1;
                                llama_batch_add(
                                    *g_batch,
                                    delta_tokens[processed_tokens + i],
                                    delta_start_pos + processed_tokens + i,
                                    { 0 },
                                    final_token);
                            }

                            const int decode_result = llama_decode(g_ctx, *g_batch);
                            if (decode_result != 0) {
                                __android_log_print(
                                    ANDROID_LOG_WARN,
                                    "llama-jni",
                                    "delta mode: decode failed at token %d (result=%d), falling back to full rebuild",
                                    processed_tokens,
                                    decode_result);
                                decode_failed = true;
                                break;
                            }
                            processed_tokens += chunk_size;
                        }

                        if (decode_failed) {
                            clear_kv_cache_and_tracking();
                        } else {
                            n_prompt_tokens = (int) delta_tokens.size();
                            g_last_prefix_reused_tokens = (int) delta_start_pos;
                            for (size_t i = 0; i < delta_tokens.size(); ++i) {
                                g_history_tokens.push_back(delta_tokens[i]);
                                g_history_positions.push_back(delta_start_pos + (llama_pos) i);
                            }
                            g_last_eval_pos = sync_last_eval_pos_from_memory();
                            g_last_prompt_was_multimodal = false;
                            delta_mode = true;
                            __android_log_print(
                                ANDROID_LOG_INFO,
                                "llama-jni",
                                "Delta eval: %d new tokens at pos %d (kv total now %d)",
                                n_prompt_tokens,
                                (int) delta_start_pos,
                                (int) g_last_eval_pos);
                        }
                    }
                }
            }
        }

        if (!delta_mode) {
            if (!tokenizePrompt(promptStr.c_str(), promptStr.size(), tokens)) {
                g_generating = false;
                env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), "Failed to tokenize prompt");
                return;
            }

            n_prompt_tokens = (int) tokens.size();

            if (g_history_tokens.empty() && sync_last_eval_pos_from_memory() > 0) {
            // We have KV state but no trusted token metadata (for example after state restore).
            // Rebuild from scratch rather than attempting unsafe prefix reuse.
            clear_kv_cache_and_tracking();
            __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Cleared untracked KV cache before prompt rebuild");
            }

            const std::vector<llama_pos> old_history_positions = g_history_positions;
            size_t n_past = 0;
            while (n_past < g_history_tokens.size() && n_past < (size_t) n_prompt_tokens && g_history_tokens[n_past] == tokens[n_past]) {
                n_past++;
            }

        const size_t prefix_reused = n_past;
        bool refresh_last_token = false;
        // If the prompt perfectly matches the prefix, force one token eval to refresh logits.
        if (n_past == (size_t) n_prompt_tokens && n_past > 0) {
            n_past--;
            refresh_last_token = true;
        }

        const bool cache_diverged = n_past < g_history_tokens.size();
        g_last_prefix_reused_tokens = (int) prefix_reused;
        rebuild_from = n_past;
        if (cache_diverged) {
            const llama_pos trim_pos = old_history_positions[n_past];
            const size_t trim_index = trim_history_from_pos(trim_pos);
            rebuild_from = std::max(n_past, trim_index);
            __android_log_print(ANDROID_LOG_INFO, "llama-jni", "KV cache diverged at token %zu, trimmed from pos %d, rebuilding from token %zu",
                n_past, (int) trim_pos, rebuild_from);
        } else if (n_past > 0) {
            sync_last_eval_pos_from_memory();
            __android_log_print(ANDROID_LOG_INFO, "llama-jni", "KV cache reused prefix of %zu tokens, next pos=%d",
                n_past, (int) g_last_eval_pos);
        } else {
            sync_last_eval_pos_from_memory();
            __android_log_print(ANDROID_LOG_INFO, "llama-jni", "KV cache initialization: full evaluation (no match)");
        }

        llama_pos prompt_eval_start_pos =
            compute_prompt_eval_start_pos(rebuild_from, old_history_positions, refresh_last_token);
        if (cache_diverged && !reconcile_kv_suffix(prompt_eval_start_pos)) {
            __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Falling back to full KV rebuild after divergence");
            clear_kv_cache_and_tracking();
            rebuild_from = 0;
            prompt_eval_start_pos = 0;
            refresh_last_token = false;
        } else if (!cache_diverged && n_past > 0) {
            sync_last_eval_pos_from_memory();
            if (!refresh_last_token) {
                prompt_eval_start_pos = g_last_eval_pos;
            }
        }

        std::vector<llama_pos> prompt_positions(n_prompt_tokens, 0);
        for (size_t i = 0; i < std::min(rebuild_from, old_history_positions.size()) && i < prompt_positions.size(); ++i) {
            prompt_positions[i] = old_history_positions[i];
        }

        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Prompt tokens: %d (evaluating from token %zu at pos %d)",
            n_prompt_tokens, rebuild_from, (int) prompt_eval_start_pos);
        for (int i = 0; i < std::min(5, n_prompt_tokens); i++) {
            const char* tokentext = llama_vocab_get_text(get_model_vocab(), tokens[i]);
            __android_log_print(ANDROID_LOG_INFO, "llama-jni", "  token[%d] = %d: '%s'", i, tokens[i], tokentext);
        }

        if (n_prompt_tokens > n_ctx) {
            g_generating = false;
            env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), "Prompt too long for context");
            return;
        }

        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Evaluating prompt: %d tokens", n_prompt_tokens);
        auto prompt_start = std::chrono::high_resolution_clock::now();

        llama_batch_clear(*g_batch);
        if (!g_batch || !g_batch->token || !g_batch->logits) {
            __android_log_print(ANDROID_LOG_ERROR, "llama-jni", "ERROR: Batch is invalid before prompt eval!");
            g_generating = false;
            env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), "Batch is invalid - model may not be properly loaded");
            return;
        }

        const int n_batch = llama_n_batch(g_ctx);
        bool retried_full_prompt_rebuild = false;
        int processed_tokens = (int) rebuild_from;
        while (processed_tokens < n_prompt_tokens) {
            llama_batch_clear(*g_batch);

            int chunk_size = std::min(n_batch, n_prompt_tokens - processed_tokens);
            for (int i = 0; i < chunk_size; i++) {
                const llama_pos current_pos = prompt_eval_start_pos + (processed_tokens - (int) rebuild_from) + i;
                prompt_positions[processed_tokens + i] = current_pos;
                llama_batch_add(*g_batch, tokens[processed_tokens + i], current_pos, { 0 }, false);
            }

            if (processed_tokens + chunk_size == n_prompt_tokens && g_batch->logits) {
                g_batch->logits[g_batch->n_tokens - 1] = true;
            }

            const int decode_result = llama_decode(g_ctx, *g_batch);
            if (decode_result != 0) {
                if (!retried_full_prompt_rebuild) {
                    __android_log_print(
                        ANDROID_LOG_WARN,
                        "llama-jni",
                        "Prompt decode failed at token %d (result=%d) — retrying with full KV rebuild",
                        processed_tokens,
                        decode_result);
                    clear_kv_cache_and_tracking();
                    rebuild_from = 0;
                    prompt_eval_start_pos = 0;
                    processed_tokens = 0;
                    std::fill(prompt_positions.begin(), prompt_positions.end(), 0);
                    retried_full_prompt_rebuild = true;
                    continue;
                }

                __android_log_print(ANDROID_LOG_ERROR, "llama-jni", "ERROR: llama_decode failed at token %d, result=%d", processed_tokens, decode_result);
                g_generating = false;
                env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), "Failed to decode prompt chunk");
                return;
            }

            processed_tokens += chunk_size;
        }

        g_history_tokens.assign(tokens.begin(), tokens.begin() + n_prompt_tokens);
        g_history_positions = std::move(prompt_positions);
        g_last_eval_pos = sync_last_eval_pos_from_memory();
        g_last_prompt_was_multimodal = false;

        auto prompt_end = std::chrono::high_resolution_clock::now();
        double prompt_ms = std::chrono::duration<double, std::milli>(prompt_end - prompt_start).count();
        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Prompt evaluation took %.2f ms (%.2f ms/token)",
            prompt_ms, prompt_ms / n_prompt_tokens);
        }
    } else {
        clear_kv_cache_and_tracking();

        std::vector<mtmd_bitmap *> bitmaps;
        bitmaps.reserve(image_paths.size());
        for (const auto& image_path : image_paths) {
            mtmd_bitmap * bitmap = mtmd_helper_bitmap_init_from_file(g_mtmd, image_path.c_str());
            if (!bitmap) {
                for (mtmd_bitmap * loaded_bitmap : bitmaps) {
                    mtmd_bitmap_free(loaded_bitmap);
                }
                g_generating = false;
                std::string errorMsg = "Failed to load image for multimodal inference: " + image_path;
                env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), errorMsg.c_str());
                return;
            }
            bitmaps.push_back(bitmap);
        }

        mtmd_input_text text = {
            promptStr.c_str(),
            false,
            true,
        };
        mtmd_input_chunks * chunks = mtmd_input_chunks_init();
        if (!chunks) {
            for (mtmd_bitmap * bitmap : bitmaps) {
                mtmd_bitmap_free(bitmap);
            }
            g_generating = false;
            env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), "Failed to allocate multimodal chunks");
            return;
        }

        const int32_t tokenize_result = mtmd_tokenize(g_mtmd, chunks, &text, const_cast<const mtmd_bitmap **>(bitmaps.data()), bitmaps.size());
        if (tokenize_result != 0) {
            mtmd_input_chunks_free(chunks);
            for (mtmd_bitmap * bitmap : bitmaps) {
                mtmd_bitmap_free(bitmap);
            }
            g_generating = false;
            std::string errorMsg = "Failed to tokenize multimodal prompt: result=" + std::to_string(tokenize_result);
            env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), errorMsg.c_str());
            return;
        }

        n_prompt_tokens = (int) mtmd_helper_get_n_tokens(chunks);
        if (n_prompt_tokens > n_ctx) {
            mtmd_input_chunks_free(chunks);
            for (mtmd_bitmap * bitmap : bitmaps) {
                mtmd_bitmap_free(bitmap);
            }
            g_generating = false;
            env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), "Prompt too long for context");
            return;
        }

        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Evaluating multimodal prompt: %d tokens, %zu images", n_prompt_tokens, image_paths.size());
        auto prompt_start = std::chrono::high_resolution_clock::now();

        llama_pos new_n_past = 0;
        const int eval_result = mtmd_helper_eval_chunks(
            g_mtmd,
            g_ctx,
            chunks,
            0,
            0,
            llama_n_batch(g_ctx),
            true,
            &new_n_past
        );

        mtmd_input_chunks_free(chunks);
        for (mtmd_bitmap * bitmap : bitmaps) {
            mtmd_bitmap_free(bitmap);
        }

        if (eval_result != 0) {
            g_generating = false;
            std::string errorMsg = "Failed to evaluate multimodal prompt chunks: result=" + std::to_string(eval_result);
            env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), errorMsg.c_str());
            return;
        }

        g_last_eval_pos = new_n_past;
        g_last_prompt_was_multimodal = true;

        auto prompt_end = std::chrono::high_resolution_clock::now();
        double prompt_ms = std::chrono::duration<double, std::milli>(prompt_end - prompt_start).count();
        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Multimodal prompt evaluation took %.2f ms (%.2f ms/token)",
            prompt_ms, prompt_ms / std::max(n_prompt_tokens, 1));
    }

    // Sample and generate tokens
    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "=== GENERATING TOKENS ===");

    // Verify sampler is valid
    if (!g_sampler) {
        __android_log_print(ANDROID_LOG_ERROR, "llama-jni", "ERROR: sampler is NULL!");
        g_generating = false;
        env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), "Sampler is NULL");
        return;
    }

    auto gen_start = std::chrono::high_resolution_clock::now();

    const bool thinking_budget_enabled = reasoningBudget > 0;
    const bool template_uses_bracket_thinking = template_thinking_open_tag == "[THINK]";
    std::string expected_end_tag = template_uses_bracket_thinking ? "[/THINK]" : "</think>";
    std::string expected_force_close = template_uses_bracket_thinking ? "\n[/THINK]\n" : "\n</think>\n";
    std::string thinking_tag_probe;
    bool thinking_phase_seen = thinking_budget_enabled && template_forced_thinking_open;
    g_in_thinking_phase = thinking_phase_seen;
    g_think_token_count = 0;

    __android_log_print(
        ANDROID_LOG_INFO,
        "llama-jni",
        "Thinking budget configured: enabled=%d, forced_open=%d, budget=%d",
        thinking_budget_enabled ? 1 : 0,
        template_forced_thinking_open ? 1 : 0,
        reasoningBudget);

    if (thinking_phase_seen) {
        // The template already opened the thinking section inside the prompt, so
        // generated tokens contain reasoning and a closing tag but no opening tag.
        // Emit a synthetic opener so downstream streaming classification remains correct.
        jstring openingThinkTag = env->NewStringUTF(template_thinking_open_tag.c_str());
        if (openingThinkTag) {
            env->CallVoidMethod(g_callback, onTokenMethod, openingThinkTag);
            env->DeleteLocalRef(openingThinkTag);
            if (env->ExceptionCheck()) {
                env->ExceptionClear();
                __android_log_print(ANDROID_LOG_ERROR, "llama-jni", "onToken callback threw during synthetic think open");
            }
        }
    }

    TokenProcessor processor;

    // Get special tokens and vocab
    llama_token eos_token = llama_vocab_eos(get_model_vocab());

    // Generation loop using official llama.cpp sampler
    while (g_generating && n_generated_tokens < maxTokens) {
        // Verify logits are available before sampling
        float* logits = llama_get_logits(g_ctx);
        if (!logits) {
            __android_log_print(ANDROID_LOG_ERROR, "llama-jni", "ERROR: No logits available before sampling!");
            break;
        }

        // Sample using official llama.cpp sampler chain
        // idx=-1 means sample from the last token's logits
        llama_token token = llama_sampler_sample(g_sampler, g_ctx, -1);

        // Check for standard stop tokens (EOS/EOT)
        if (token == eos_token || token == llama_vocab_eot(get_model_vocab())) {
            __android_log_print(ANDROID_LOG_DEBUG, "llama-jni", "Stop token (EOS/EOT) reached at token %d", n_generated_tokens);
            break;
        }

        // Get token text BEFORE accepting - needed for thinking limit check
        char tokenBuffer[256];
        // Preserve rendered special-token text so reasoning and tool-call markers
        // reach the stream parser. EOS/EOT tokens are filtered above.
        int tokenLen = llama_token_to_piece(get_model_vocab(), token, tokenBuffer, sizeof(tokenBuffer) - 1, 0, true);
        
        // Add piece to buffer if valid (clamp to buffer size for safety)
        if (tokenLen > 0) {
            processor.append(tokenBuffer, std::min(tokenLen, (int)(sizeof(tokenBuffer) - 1)));
            if (thinking_budget_enabled && !thinking_phase_seen) {
                thinking_tag_probe.append(tokenBuffer, std::min(tokenLen, (int)(sizeof(tokenBuffer) - 1)));
                if (thinking_tag_probe.find("<think>") != std::string::npos) {
                    expected_end_tag = "</think>";
                    expected_force_close = "\n</think>\n";
                    g_in_thinking_phase = true;
                } else if (thinking_tag_probe.find("[THINK]") != std::string::npos) {
                    expected_end_tag = "[/THINK]";
                    expected_force_close = "\n[/THINK]\n";
                    g_in_thinking_phase = true;
                }
                if (g_in_thinking_phase) {
                    thinking_phase_seen = true;
                    g_think_token_count = 0;
                    thinking_tag_probe.clear();
                    __android_log_print(ANDROID_LOG_DEBUG, "llama-jni", "Opening thinking tag detected");
                } else if (thinking_tag_probe.size() > 32) {
                    thinking_tag_probe.erase(0, thinking_tag_probe.size() - 32);
                }
            }
        }

        // ============================================================
        // Thinking token limit enforcement
        // Check BEFORE accepting the token to properly handle limit
        // ============================================================
        if (g_in_thinking_phase) {
            // Check for natural end tag in the whole buffer (robust against split tags)
            if (processor.contains_tag(expected_end_tag)) {
                g_in_thinking_phase = false;
                __android_log_print(ANDROID_LOG_DEBUG, "llama-jni", "End of thinking detected in buffer at token %d", n_generated_tokens);
            } else {
                // Check if adding this token would exceed the limit
                if (reached_reasoning_budget(g_think_token_count, reasoningBudget)) {
                    // === HARD LIMIT HIT - Force close thinking ===
                    const char* force_close = expected_force_close.c_str();

                    __android_log_print(ANDROID_LOG_WARN, "llama-jni",
                        "Hard think limit %d reached at token %d - forcing end of thinking",
                        reasoningBudget, n_generated_tokens);

                    // Stream forced close to UI
                    jstring forceStr = env->NewStringUTF(force_close);
                    if (forceStr) {
                        env->CallVoidMethod(g_callback, onTokenMethod, forceStr);
                        env->DeleteLocalRef(forceStr);
                        if (env->ExceptionCheck()) {
                            env->ExceptionClear();
                            __android_log_print(ANDROID_LOG_ERROR, "llama-jni", "onToken callback threw during force-close");
                        }
                    }

                    // CRITICAL: Inject forced close into KV cache so model sees it
                    std::vector<llama_token> force_tokens(64);
                    int n_force = llama_tokenize(get_model_vocab(),
                        force_close, strlen(force_close),
                        force_tokens.data(), force_tokens.size(),
                        false, true);

                    if (n_force > 0) {
                        llama_pos force_pos = g_last_eval_pos;

                        // Decode in chunks so a small n_batch cannot overflow the batch buffers
                        const int force_batch_cap = std::max(1, (int) llama_n_batch(g_ctx));
                        int decode_res = 0;
                        for (int done = 0; done < n_force && decode_res == 0; ) {
                            llama_batch_clear(*g_batch);
                            const int chunk = std::min(force_batch_cap, n_force - done);
                            for (int i = 0; i < chunk; ++i) {
                                llama_batch_add(*g_batch, force_tokens[done + i],
                                    force_pos + done + i, {0}, (done + i == n_force - 1));
                            }
                            decode_res = llama_decode(g_ctx, *g_batch);
                            done += chunk;
                        }

                        if (decode_res != 0) {
                            __android_log_print(ANDROID_LOG_ERROR, "llama-jni",
                                "ERROR: llama_decode failed for force-close (err %d)", decode_res);
                        } else {
                            // Add force tokens to history to keep KV cache strictly synchronized
                            for (int i = 0; i < n_force; ++i) {
                                g_history_tokens.push_back(force_tokens[i]);
                                g_history_positions.push_back(force_pos + i);
                            }
                            g_last_eval_pos = sync_last_eval_pos_from_memory();
                        }
                    }

                    // Exit thinking phase
                    g_in_thinking_phase = false;

                    // Reset sampler to clear accumulated state from long thinking
                    llama_sampler_reset(g_sampler);
                    
                    // Clear processor buffer of current partial/skipped bytes
                    processor.clear();

                    // Skip the current token entirely - don't accept it
                    continue;
                }

                // Count the token if we're still in thinking phase
                g_think_token_count++;
            }
        }

        // Calculate position after thinking check (position doesn't change if we skip)
        const llama_pos current_pos = g_last_eval_pos;

        // Note: llama_sampler_sample() already accepted the token into the sampler
        // state; calling llama_sampler_accept() here again would double-count it
        // in the penalty window.

        // Extract and send valid UTF-8 sequences from buffer
        // If in thinking phase, protect the expected_end_tag from being split by extraction
        std::string to_send = processor.extract_utf8(g_in_thinking_phase ? expected_end_tag : "");

        if (!to_send.empty()) {
            jstring tokenStr = env->NewStringUTF(to_send.c_str());
            if (tokenStr) {
                env->CallVoidMethod(g_callback, onTokenMethod, tokenStr);
                env->DeleteLocalRef(tokenStr);
                if (env->ExceptionCheck()) {
                    env->ExceptionClear();
                    __android_log_print(ANDROID_LOG_ERROR, "llama-jni", "onToken callback threw - stopping generation");
                    break;
                }
            }
        }

        // Create a fresh batch for each token
        llama_batch_clear(*g_batch);

        // DEFENSIVE: Verify batch is valid before use
        if (!g_batch || !g_batch->token || !g_batch->logits) {
            __android_log_print(ANDROID_LOG_ERROR, "llama-jni", "ERROR: Batch is invalid in generation loop!");
            break;
        }

        // Add the token to batch at the correct position
        llama_batch_add(*g_batch, token, current_pos, { 0 }, true);

        // Verify context is still valid
        if (!g_ctx) {
            __android_log_print(ANDROID_LOG_ERROR, "llama-jni", "ERROR: Context is null!");
            break;
        }

        // FIXED: Decode BEFORE incrementing the counter
        int decode_result = llama_decode(g_ctx, *g_batch);
        if (decode_result != 0) {
            __android_log_print(ANDROID_LOG_ERROR, "llama-jni", "ERROR: llama_decode failed with code %d at pos %d", decode_result, current_pos);
            break;
        }

        // FIXED: Increment counter AFTER successful decode
        n_generated_tokens++;

        // ============================================================
        // Update History Tracker with Generated Token
        // ============================================================
        g_history_tokens.push_back(token);
        g_history_positions.push_back(current_pos);
        g_last_eval_pos = sync_last_eval_pos_from_memory();

        if (n_generated_tokens % 100 == 0) {
            __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Generated %d tokens so far...", n_generated_tokens);
        }
    }
    // Flush any UTF-8 bytes still held for incomplete sequences or tag lookahead.
    if (onTokenMethod && g_callback) {
        const std::string trailing = processor.extract_utf8("");
        if (!trailing.empty()) {
            jstring tokenStr = env->NewStringUTF(trailing.c_str());
            if (tokenStr) {
                env->CallVoidMethod(g_callback, onTokenMethod, tokenStr);
                if (env->ExceptionCheck()) {
                    env->ExceptionClear();
                    __android_log_print(ANDROID_LOG_ERROR, "llama-jni", "JNI exception flushing trailing tokens");
                }
                env->DeleteLocalRef(tokenStr);
            }
        }
    }

    auto gen_end = std::chrono::high_resolution_clock::now();
    double gen_ms = std::chrono::duration<double, std::milli>(gen_end - gen_start).count();
    double ms_per_token = n_generated_tokens > 0 ? gen_ms / n_generated_tokens : 0;

    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "=== GENERATION COMPLETE ===");
    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Generated %d tokens in %.2f ms", n_generated_tokens, gen_ms);
    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Average: %.2f ms/token", ms_per_token);
    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Estimated speed: %.1f tokens/second", 1000.0 / ms_per_token);
    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "==========================");

    env->CallVoidMethod(
        g_callback,
        onCompleteMethod,
        n_prompt_tokens,
        n_generated_tokens,
        g_last_prefix_reused_tokens);

    g_generating = false;
}

JNIEXPORT void JNICALL
Java_com_browntowndev_enclave_core_infrastructure_inference_llama_JniLlamaEngine_nativeStopCompletion(
    JNIEnv* env,
    jobject /* this */
) {
    g_generating = false;
    __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Generation stopped by user");
}

// Get current context size (n_ctx from config)
JNIEXPORT jint JNICALL
Java_com_browntowndev_enclave_core_infrastructure_inference_llama_JniLlamaEngine_nativeGetContextSize(
    JNIEnv* env,
    jobject /* this */
) {
    if (!g_ctx) {
        return 0;
    }
    return llama_n_ctx(g_ctx);
}

// Get current KV cache token count (positions used)
JNIEXPORT jint JNICALL
Java_com_browntowndev_enclave_core_infrastructure_inference_llama_JniLlamaEngine_nativeGetContextUsage(
    JNIEnv* env,
    jobject /* this */
) {
    if (!g_ctx) {
        return 0;
    }

    return (jint) sync_last_eval_pos_from_memory();
}

// Compress context using position division
// factor: divisor for positions (e.g., 2 halves the context window)
// Returns true if compression was successful, false otherwise
JNIEXPORT jboolean JNICALL
Java_com_browntowndev_enclave_core_infrastructure_inference_llama_JniLlamaEngine_nativeCompressContext(
    JNIEnv* env,
    jobject /* this */,
    jint seqId,
    jint factor
) {
    if (!g_ctx) {
        __android_log_print(ANDROID_LOG_WARN, "llama-jni", "Compress context: no context");
        return JNI_FALSE;
    }

    llama_memory_t mem = llama_get_memory(g_ctx);
    if (!mem) {
        __android_log_print(ANDROID_LOG_WARN, "llama-jni", "Compress context: no memory");
        return JNI_FALSE;
    }

    // llama_memory_seq_div divides all positions in the sequence by the factor
    // This effectively compresses the context window
    // seqId = 0 means apply to all sequences
    // p0 = -1 means from the beginning
    // p1 = -1 means to the end
    llama_memory_seq_div(mem, seqId, -1, -1, factor);

    if (seqId == 0) {
        for (llama_pos & pos : g_history_positions) {
            pos /= factor;
        }
        g_last_eval_pos = sync_last_eval_pos_from_memory();
        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Context compressed by factor %d, next pos=%d",
            factor, (int) g_last_eval_pos);
    } else {
        sync_last_eval_pos_from_memory();
        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "Context compressed by factor %d", factor);
    }

    return JNI_TRUE;
}

// Get state size for save/load (in bytes)
JNIEXPORT jint JNICALL
Java_com_browntowndev_enclave_core_infrastructure_inference_llama_JniLlamaEngine_nativeGetStateSize(
    JNIEnv* env,
    jobject /* this */
) {
    if (!g_ctx) {
        return 0;
    }
    return (jint)llama_state_get_size(g_ctx);
}

// Save state to byte array
JNIEXPORT jbyteArray JNICALL
Java_com_browntowndev_enclave_core_infrastructure_inference_llama_JniLlamaEngine_nativeGetState(
    JNIEnv* env,
    jobject /* this */
) {
    if (!g_ctx) {
        return nullptr;
    }

    size_t size = llama_state_get_size(g_ctx);
    if (size == 0) {
        return nullptr;
    }

    std::vector<uint8_t> state(size);
    size_t written = llama_state_get_data(g_ctx, state.data(), size);

    if (written == 0) {
        __android_log_print(ANDROID_LOG_ERROR, "llama-jni", "Failed to get state data");
        return nullptr;
    }

    jbyteArray result = env->NewByteArray(written);
    if (result) {
        env->SetByteArrayRegion(result, 0, written, (jbyte*)state.data());
    }

    return result;
}

// Load state from byte array
JNIEXPORT jboolean JNICALL
Java_com_browntowndev_enclave_core_infrastructure_inference_llama_JniLlamaEngine_nativeSetState(
    JNIEnv* env,
    jobject /* this */,
    jbyteArray stateArray
) {
    if (!g_ctx || !stateArray) {
        return JNI_FALSE;
    }

    jsize size = env->GetArrayLength(stateArray);
    if (size == 0) {
        return JNI_FALSE;
    }

    jbyte* bytes = env->GetByteArrayElements(stateArray, nullptr);
    if (!bytes) {
        return JNI_FALSE;
    }

    bool ok = llama_state_set_data(g_ctx, (uint8_t*)bytes, size);

    env->ReleaseByteArrayElements(stateArray, bytes, JNI_ABORT);

    if (ok) {
        clear_history_tracking();
        g_last_eval_pos = sync_last_eval_pos_from_memory();
        __android_log_print(ANDROID_LOG_INFO, "llama-jni", "State restored successfully (%d bytes), next pos=%d, prefix metadata invalidated",
            size, (int) g_last_eval_pos);
    } else {
        __android_log_print(ANDROID_LOG_ERROR, "llama-jni", "Failed to restore state");
    }

    return ok ? JNI_TRUE : JNI_FALSE;
}

} // extern "C"
