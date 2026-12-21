package org.accesspath.prototype

data class VisionBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    init { require(left in 0f..1f && top in 0f..1f && right in 0f..1f && bottom in 0f..1f) }
}

data class VisionDetection(
    val label: String,
    val confidence: Float,
    val box: VisionBox,
    val timestampMillis: Long,
    val source: String = "REAL"
)

data class PreviewBox(val left: Float, val top: Float, val width: Float, val height: Float)

data class TrialTally(
    val correct: Map<String, Int> = emptyMap(),
    val missed: Map<String, Int> = emptyMap(),
    val falsePositives: Int = 0,
    val correctNegatives: Int = 0
) {
    fun hit(label: String): TrialTally = copy(correct = correct + (label to ((correct[label] ?: 0) + 1)))
    fun miss(label: String): TrialTally = copy(missed = missed + (label to ((missed[label] ?: 0) + 1)))
    fun negativeFalse(): TrialTally = copy(falsePositives = falsePositives + 1)
    fun negativeCorrect(): TrialTally = copy(correctNegatives = correctNegatives + 1)
    fun summary(): String = VisionLogic.targets.drop(1).joinToString("; ") { label ->
        "$label ${correct[label] ?: 0}/${(correct[label] ?: 0) + (missed[label] ?: 0)}"
    } + "; false detections $falsePositives/${falsePositives + correctNegatives} negative scenes"
}

object VisionLogic {
    const val scoreThreshold = 0.4f // Human-approved M01 debug experiment; acceptance gate stays 8/10.
    val targets = listOf("All", "person", "chair", "bottle", "backpack", "cup")
    fun visible(detections: List<VisionDetection>, target: String, nowMillis: Long): List<VisionDetection> =
        detections.filter { it.label in targets.drop(1) && (target == "All" || it.label == target) && it.confidence >= scoreThreshold && nowMillis - it.timestampMillis <= 1_000L && nowMillis >= it.timestampMillis }
    fun horizontalPosition(box: VisionBox): String = when {
        (box.left + box.right) / 2f < 0.33f -> "left"
        (box.left + box.right) / 2f > 0.67f -> "right"
        else -> "center"
    }
    fun previewBox(box: VisionBox, imageWidth: Int, imageHeight: Int, viewWidth: Float, viewHeight: Float): PreviewBox {
        require(imageWidth > 0 && imageHeight > 0 && viewWidth > 0 && viewHeight > 0)
        val scale = maxOf(viewWidth / imageWidth, viewHeight / imageHeight)
        val dx = (viewWidth - imageWidth * scale) / 2f
        val dy = (viewHeight - imageHeight * scale) / 2f
        return PreviewBox(
            dx + box.left * imageWidth * scale,
            dy + box.top * imageHeight * scale,
            (box.right - box.left) * imageWidth * scale,
            (box.bottom - box.top) * imageHeight * scale
        )
    }
}
