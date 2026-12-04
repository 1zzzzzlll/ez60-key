package net.neet.zoom.core.model

/**
 * `GET /app-third/api/car/manual` 返回的一条驾驶指南记录。
 *
 * 这个接口一次返回**全车系**的说明书列表，[itemCode] 就是车系码。
 * 按 `seriesCode == itemCode` 过滤出本车对应条目，
 * 一条都没对上就提示「暂无驾驶指南」——不要把整个列表铺给用户看。
 */
data class ManualDoc(
    val contentId: String = "",
    val contentName: String = "",
    val contentImg: String = "",
    /** `pdf` 下载后本地渲染，其余（如 `url`）走 WebView 加载。 */
    val ext: String = "",
    /** 车系码，和 [Session.seriesCode] 比。 */
    val itemCode: String = "",
    val manualUrl: String = "",
) {
    val isPdf: Boolean get() = ext.equals("pdf", true)
    val readable: Boolean get() = manualUrl.startsWith("http", true)
    val title: String get() = contentName.ifBlank { "驾驶指南" }
}

/** 按车系码筛选本车说明书；衍生年款（如 `J90K-26CY2`）无独立条目时回退到主车系码（`J90K`）。 */
fun List<ManualDoc>.forSeries(seriesCode: String): List<ManualDoc> {
    if (seriesCode.isBlank()) return emptyList()
    val exact = filter { it.itemCode.equals(seriesCode, true) }
    if (exact.isNotEmpty()) return exact
    val base = seriesCode.substringBefore('-').trim()
    return if (base.isNotBlank() && !base.equals(seriesCode, true)) {
        filter { it.itemCode.equals(base, true) }
    } else {
        emptyList()
    }
}
