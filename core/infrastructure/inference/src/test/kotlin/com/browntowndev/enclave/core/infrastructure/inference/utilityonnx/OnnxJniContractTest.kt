package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

import ai.onnxruntime.MapInfo
import ai.onnxruntime.NodeInfo
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OnnxValue
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import ai.onnxruntime.SequenceInfo
import ai.onnxruntime.TensorInfo
import ai.onnxruntime.ValueInfo
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

/**
 * Verifies the exact `ai.onnxruntime.*` classes and constructors resolved by name from
 * `libonnxruntime4j_jni.so` (`Java_ai_onnxruntime_OrtSession_getInputInfo` and siblings, ENC-870).
 */
class OnnxJniContractTest {
    @Test
    fun `jni-referenced onnxruntime classes and constructors exist with expected signatures`() {
        val jniClasses =
            listOf(
                NodeInfo::class.java,
                TensorInfo::class.java,
                ValueInfo::class.java,
                OnnxTensor::class.java,
                OnnxValue::class.java,
                MapInfo::class.java,
                SequenceInfo::class.java,
                OrtException::class.java,
                OrtSession::class.java,
            )
        jniClasses.forEach { clazz ->
            assertNotNull(Class.forName(clazz.name))
        }

        // NodeInfo.<init>(Ljava/lang/String;Lai/onnxruntime/ValueInfo;)V
        assertNotNull(NodeInfo::class.java.getConstructor(String::class.java, ValueInfo::class.java))
        // TensorInfo.<init>([J[Ljava/lang/String;I)V
        assertNotNull(
            TensorInfo::class.java.getDeclaredConstructor(
                LongArray::class.java,
                Array<String>::class.java,
                Int::class.javaPrimitiveType,
            ),
        )
    }
}
