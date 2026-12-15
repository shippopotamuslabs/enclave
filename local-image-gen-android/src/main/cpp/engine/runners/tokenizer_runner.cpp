#include "tokenizer_runner.h"

#include "clip_prompt_utils.h"

#include <algorithm>
#include <fstream>

#ifdef ENCLAVE_DIFFUSION_HAS_TOKENIZERS_CPP
#include <tokenizers_cpp.h>
#endif

namespace enclave::diffusion {
namespace {

std::vector<int32_t> normalizeClipTokens(const std::vector<int32_t>& encoded, int max_tokens) {
    const int count = std::max(max_tokens, 0);
    std::vector<int32_t> tokens;
    tokens.reserve(static_cast<size_t>(count));
    if (count == 0) {
        return tokens;
    }
    tokens.push_back(kClipBosToken);
    for (int32_t token : encoded) {
        if (static_cast<int>(tokens.size()) >= count - 1) {
            break;
        }
        if (token != kClipBosToken && token != kClipEosToken) {
            tokens.push_back(token);
        }
    }
    tokens.push_back(kClipEosToken);
    while (static_cast<int>(tokens.size()) < count) {
        tokens.push_back(kClipEosToken);
    }
    tokens.resize(static_cast<size_t>(count));
    tokens.back() = kClipEosToken;
    return tokens;
}

}  // namespace

bool TokenizerRunner::load(const std::string& tokenizer_json, std::string& error) {
#ifndef ENCLAVE_DIFFUSION_HAS_TOKENIZERS_CPP
    // No degraded mode (ENC-946): a build without tokenizers-cpp linked has
    // no tokenizer at all. Fail loudly here so generation stops with an
    // engine-init error instead of conditioning on fabricated token ids.
    (void)tokenizer_json;
    error = "Tokenizer support is not linked into this build.";
    return false;
#else
    std::ifstream in(tokenizer_json, std::ios::binary);
    if (!in) {
        error = "Missing tokenizer.json.";
        return false;
    }
    std::string blob((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
    auto tokenizer = tokenizers::Tokenizer::FromBlobJSON(blob);
    if (!tokenizer) {
        error = "Failed to create tokenizer from tokenizer.json.";
        return false;
    }
    tokenizer_ = std::move(tokenizer);
    tokenizer_path_ = tokenizer_json;
    return true;
#endif
}

void TokenizerRunner::unload() {
#ifdef ENCLAVE_DIFFUSION_HAS_TOKENIZERS_CPP
    tokenizer_.reset();
#endif
    tokenizer_path_.clear();
}

bool TokenizerRunner::isLoaded() const {
#ifdef ENCLAVE_DIFFUSION_HAS_TOKENIZERS_CPP
    return tokenizer_ != nullptr;
#else
    return false;
#endif
}

std::vector<int32_t> TokenizerRunner::encode(const std::string& prompt, int max_tokens) const {
#ifdef ENCLAVE_DIFFUSION_HAS_TOKENIZERS_CPP
    if (tokenizer_) {
        return normalizeClipTokens(tokenizer_->Encode(prompt), max_tokens);
    }
#endif
    // Unreachable through the pipeline (load() gates encode), and empty on
    // purpose: callers must treat no tokens as an error, never as a prompt.
    return {};
}

}  // namespace enclave::diffusion
