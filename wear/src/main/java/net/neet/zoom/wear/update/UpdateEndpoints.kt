package net.neet.zoom.wear.update

data class UpdateEndpoints(val apiUrl: String, val downloadPrefix: String, val mirrors: List<String>) {
    internal fun unavailableMessage(debuggable: Boolean): String? =
        if (debuggable && this == GitHub) "表测版请通过 ADB 更新；正式版请打开「zoom」。" else null

    companion object {
        val GitHub = UpdateEndpoints(
            apiUrl = "https://api.github.com/repos/1zzzzzlll/ez60-key/releases?per_page=30",
            downloadPrefix = "https://github.com/1zzzzzlll/ez60-key/releases/download/",
            mirrors = listOf("", "https://ghfast.top/", "https://gh-proxy.com/"),
        )

        // 调试包用本机的测试服务器，地址后面直接拼上同样的路径，镜像站代理不了本机地址。
        // 地址末尾的斜杠可写可不写，少了就补上，否则拼出来的地址少一个斜杠。
        fun fromBaseUrl(base: String): UpdateEndpoints {
            if (base.isBlank()) return GitHub
            val root = if (base.endsWith("/")) base else "$base/"
            return UpdateEndpoints(
                apiUrl = root + "repos/1zzzzzlll/ez60-key/releases?per_page=30",
                downloadPrefix = root + "1zzzzzlll/ez60-key/releases/download/",
                mirrors = listOf(""),
            )
        }
    }
}
