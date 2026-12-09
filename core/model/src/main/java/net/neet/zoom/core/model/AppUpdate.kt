package net.neet.zoom.core.model

data class AppReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val notes: String,
    val apkName: String,
    val apkUrl: String,
    val sha256Url: String = "",
    val htmlUrl: String,
    val sizeBytes: Long = 0L,
)

data class AppUpdateUiState(
    val checking: Boolean = false,
    val available: AppReleaseInfo? = null,
    val dialogOpen: Boolean = false,
    val downloading: Boolean = false,
    val progressPercent: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val readyApkPath: String = "",
    val awaitingInstallPermission: Boolean = false,
    val error: String = "",
)

fun cleanAppVersionName(raw: String): String =
    raw.trim().removePrefix("v").removePrefix("V")

fun isNewerAppVersion(currentVersion: String, remoteTagOrVersion: String): Boolean {
    if (remoteTagOrVersion.none { it.isDigit() }) return false
    val (curParts, curRawSuffix) = parseVersionParts(currentVersion)
    val (remParts, remSuffix) = parseVersionParts(remoteTagOrVersion)
    val maxLen = maxOf(curParts.size, remParts.size)
    for (i in 0 until maxLen) {
        val c = curParts.getOrElse(i) { 0 }
        val r = remParts.getOrElse(i) { 0 }
        if (r > c) return true
        if (r < c) return false
    }
    val curSuffix = if (curRawSuffix.equals("dev", ignoreCase = true)) "" else curRawSuffix
    if (remSuffix.isNotEmpty() && curSuffix.isEmpty()) return false
    if (remSuffix.isEmpty() && curSuffix.isNotEmpty()) return true
    return false
}

private fun parseVersionParts(raw: String): Pair<List<Int>, String> {
    val clean = cleanAppVersionName(raw).substringBefore('+')
    val dash = clean.indexOf('-')
    val core = if (dash >= 0) clean.substring(0, dash) else clean
    val suffix = if (dash >= 0) clean.substring(dash + 1).trim() else ""
    val parts = core.split('.').map { seg -> seg.trim().toIntOrNull() ?: 0 }
    return parts to suffix
}

fun parseSha256Text(raw: String): String? {
    val clean = raw.trimStart('\uFEFF').trim()
    return SHA256_REGEX.find(clean)?.groupValues?.get(1)?.lowercase()
}

fun cleanReleaseNotes(raw: String): String {
    val normalized = raw.replace("\r\n", "\n").replace('\r', '\n')
    val lines = normalized.lines()
    val out = ArrayList<String>(lines.size)
    var skippedTopHeading = false
    for (line in lines) {
        val trimmed = line.trim()
        if (!skippedTopHeading && out.isEmpty() && (trimmed.startsWith("# ") || trimmed.startsWith("## "))) {
            val headingText = trimmed.trimStart('#').trim()
            if (headingText.contains("ez60-key", ignoreCase = true) ||
                headingText.contains("versionCode", ignoreCase = true)
            ) {
                skippedTopHeading = true
                continue
            }
        }
        val transformed = when {
            trimmed.startsWith("### ") -> "【${trimmed.removePrefix("### ").trim()}】"
            trimmed.startsWith("## ") -> "【${trimmed.removePrefix("## ").trim()}】"
            else -> line
        }
            .replace(MD_LINK_REGEX, "$1")
            .replace("**", "")
            .replace("`", "")
        out += transformed
    }
    return out.joinToString("\n")
        .replace(MULTI_NEWLINE_REGEX, "\n\n")
        .trim()
}

private val SHA256_REGEX = Regex("""\b([0-9a-fA-F]{64})\b""")
private val MD_LINK_REGEX = Regex("""\[([^\]]+)]\([^)]+\)""")
private val MULTI_NEWLINE_REGEX = Regex("""\n{3,}""")
