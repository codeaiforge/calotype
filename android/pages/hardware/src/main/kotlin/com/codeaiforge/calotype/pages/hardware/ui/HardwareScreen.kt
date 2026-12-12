// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.hardware.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codeaiforge.calotype.shared.hardware.Hardware
import com.codeaiforge.calotype.shared.ui.components.PageTopBar
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import java.util.Locale

/**
 * Debug builds only: the [Hardware] snapshot as label/value rows (ADR-0029). A developer tool, not
 * in Figma; it reuses Settings' section style. [hardware] is null while the probe runs.
 */
@Composable
fun HardwareScreen(hardware: Hardware?, onBack: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(CalotypeColor.BgCanvas)
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
    ) {
        PageTopBar("Hardware", onBack)
        if (hardware == null) {
            Text("Probing…", style = CalotypeType.Text14Regular, color = CalotypeColor.TextSecondary, modifier = Modifier.padding(20.dp))
        } else {
            sections(hardware).forEach { (title, rows) -> Section(title, rows) }
        }
    }
}

private fun yes(b: Boolean) = if (b) "yes" else "no"

/** The snapshot as (section, rows of label to value). */
internal fun sections(h: Hardware): List<Pair<String, List<Pair<String, String>>>> = listOf(
    "Cameras" to
        h.cameras.map { c ->
            val caps =
                listOfNotNull(
                    "RAW".takeIf { c.raw },
                    "manual".takeIf { c.manualSensor },
                    "YUV reprocess".takeIf { c.yuvReprocessing },
                    "OIS".takeIf { c.ois },
                    "logical".takeIf { c.logical }
                )
            val mm = c.equivalentMm?.let { "%.0f mm".format(Locale.ROOT, it) } ?: "? mm"
            "Camera ${c.id}" to (listOf(c.facing, c.hardwareLevel, mm) + caps).joinToString(", ")
        },
    "GPU" to
        listOf(
            "Vulkan" to (h.gpu.vulkanVersion?.let { "$it, level ${h.gpu.vulkanLevel ?: "?"}" } ?: "no"),
            "Core backend" to (h.gpu.coreBackend ?: "unknown"),
            "Core adapter" to (h.gpu.coreAdapter ?: "unknown")
        ),
    "NPU" to listOf("Path" to (h.npu ?: "not known yet")),
    "Display" to
        listOf(
            "HDR types" to h.display.hdrTypes.ifEmpty { listOf("none") }.joinToString(", "),
            "Max luminance" to (h.display.maxLuminanceNits?.let { "%.0f nits".format(Locale.ROOT, it) } ?: "unknown"),
            "HDR/SDR ratio" to yes(h.display.hdrSdrRatioAvailable)
        ),
    "Sensors" to listOf("Gyroscope" to if (h.sensors.gyroscope) "yes, up to ${h.sensors.gyroscopeMaxHz} Hz" else "no"),
    "Thermal and performance" to
        listOf("Thermal headroom" to yes(h.performance.thermalHeadroom), "Performance hint" to yes(h.performance.performanceHint)),
    "Memory and CPU" to
        listOf(
            "RAM" to "${h.memory.totalRamMb} MB",
            "Memory class" to "${h.memory.memoryClassMb} MB",
            "Low-RAM device" to yes(h.memory.lowRamDevice),
            "CPU cores" to h.memory.cpuCores.toString()
        )
)

@Composable
private fun Section(title: String, rows: List<Pair<String, String>>) {
    Text(
        title.uppercase(),
        style = CalotypeType.Text12Semibold.copy(letterSpacing = 0.72.sp),
        color = CalotypeColor.TextSecondary,
        modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 7.dp).semantics { heading() }
    )
    Column(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .background(CalotypeColor.Surface1, RoundedCornerShape(CalotypeRadius.R14))
    ) {
        rows.forEach { (label, value) ->
            // One TalkBack stop per row: "Gyroscope, yes, up to 400 Hz".
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .semantics(mergeDescendants = true) {}
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(label, style = CalotypeType.Text14Regular, color = CalotypeColor.TextPrimary, modifier = Modifier.weight(1f))
                Text(
                    value,
                    style = CalotypeType.Text14Regular,
                    color = CalotypeColor.TextSecondary,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1.4f)
                )
            }
        }
    }
}
