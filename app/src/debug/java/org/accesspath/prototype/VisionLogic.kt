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

object VisionLogic {
    val targets = listOf("All", "person", "chair", "bottle", "backpack", "cup")
    fun visible(detections: List<VisionDetection>, target: String, nowMillis: Long): List<VisionDetection> =
        detections.filter { (target == "All" || it.label == target) && it.confidence >= 0.6f && nowMillis - it.timestampMillis <= 1_000L && nowMillis >= it.timestampMillis }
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
