// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ml

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.BuiltinNpuAcceleratorProvider
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.TensorBuffer

private const val TAG = "CalotypeModels"

/** Where a model runs, in the order tried: the NPU (MediaTek APU), then the GPU, then the CPU. */
enum class ModelAccelerator(internal val litert: Accelerator, val label: String) {
    NPU(Accelerator.NPU, "npu"),
    GPU(Accelerator.GPU, "gpu"),
    CPU(Accelerator.CPU, "cpu")
}

/**
 * The accelerator the models try first (ADR-0027). The GPU until the phone measurement
 * (docs/tests/model-accelerators.md) shows the NPU faster with the same output; then set NPU.
 * Whatever this says, a model that does not compile or run there moves down [fallbackChain].
 */
val PREFERRED_ACCELERATOR = ModelAccelerator.GPU

/** [preferred] and every accelerator after it: NPU → GPU → CPU. */
internal fun fallbackChain(preferred: ModelAccelerator): List<ModelAccelerator> = ModelAccelerator.entries.drop(preferred.ordinal)

/**
 * A model's purpose as the processing record lists it, with where it ran, e.g. "faces on gpu".
 * The record has no field of its own for the accelerator yet (ADR-0027).
 */
internal fun recordedPurpose(purpose: String, accelerator: ModelAccelerator) = "$purpose on ${accelerator.label}"

/** A compiled model, its buffers, and the accelerator it compiled and ran a first time on. */
internal class LoadedModel(
    private val model: CompiledModel,
    val accelerator: ModelAccelerator,
    val inputs: List<TensorBuffer>,
    val outputs: List<TensorBuffer>
) : AutoCloseable {
    fun run(vararg input: FloatArray): List<TensorBuffer> {
        input.forEachIndexed { i, data -> inputs[i].writeFloat(data) }
        model.run(inputs, outputs)
        return outputs
    }

    /** The last run's inference time as LiteRT measured it, in ns. */
    val lastInferenceNs: Long get() = model.lastNativeInferenceDurationNanoseconds

    override fun close() {
        (inputs + outputs).forEach { it.close() }
        model.close()
    }
}

/**
 * Compiles models on the accelerators of [fallbackChain]. The NPU needs MediaTek's dispatch and
 * compiler plugin (litert-npu-runtime-mediatek, in the app's native library folder) and the
 * phone's NeuroPilot libraries; its environment is created only when the NPU is tried.
 */
internal class ModelRuntime(private val context: Context) : AutoCloseable {
    private val plain = Environment.create()
    private var npu: Environment? = null
    private var npuFailed = false

    private fun environment(accelerator: ModelAccelerator): Environment? {
        if (accelerator != ModelAccelerator.NPU) return plain
        if (npu == null && !npuFailed) {
            npu = runCatching { Environment.create(BuiltinNpuAcceleratorProvider(context)) }
                .onFailure { Log.w(TAG, "no NPU environment", it) }
                .getOrNull()
            npuFailed = npu == null
        }
        return npu
    }

    /**
     * [file] compiled on [accelerator] and run once on zeros, or an exception. Ops the
     * accelerator cannot take run on the CPU, as LiteRT places them.
     */
    fun loadOn(file: String, accelerator: ModelAccelerator): LoadedModel {
        val env = environment(accelerator) ?: error("no NPU environment")
        val accelerators = setOf(accelerator.litert, Accelerator.CPU)
        val model = CompiledModel.create(context.assets, file, CompiledModel.Options(accelerators), env)
        val buffers = mutableListOf<TensorBuffer>()
        try {
            val inputs = model.createInputBuffers().also { buffers += it }
            val outputs = model.createOutputBuffers().also { buffers += it }
            // A first run: some accelerators compile or fail only when they first run.
            model.run(inputs, outputs)
            return LoadedModel(model, accelerator, inputs, outputs)
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception
        ) {
            buffers.forEach { it.close() }
            model.close()
            throw e
        }
    }

    /** [file] on the first accelerator of [fallbackChain] from [preferred] that compiles and runs it. */
    fun load(file: String, preferred: ModelAccelerator = PREFERRED_ACCELERATOR): LoadedModel {
        var last: Exception? = null
        for (accelerator in fallbackChain(preferred)) {
            val start = SystemClock.elapsedRealtime()
            try {
                return loadOn(file, accelerator).also {
                    Log.i(TAG, "$file on ${accelerator.label}, compiled and run once in ${SystemClock.elapsedRealtime() - start} ms")
                }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception
            ) {
                Log.w(TAG, "$file does not run on ${accelerator.label}; trying the next accelerator", e)
                last = e
            }
        }
        throw checkNotNull(last)
    }

    override fun close() {
        npu?.close()
        plain.close()
    }
}
