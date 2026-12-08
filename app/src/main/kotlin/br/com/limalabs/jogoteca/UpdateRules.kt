package br.com.limalabs.jogoteca

import java.net.URI

internal object UpdateRules {
    const val REPO = "joaoldsxyzbr/game-launcher"
    const val API_URL = "https://api.github.com/repos/$REPO/releases/latest"
    const val TAG_PREFIX = "app-v"
    private val TAG = Regex("app-v(0|[1-9][0-9]{0,5})\\.(0|[1-9][0-9]{0,5})\\.(0|[1-9][0-9]{0,5})")

    fun isNewer(tag: String, currentName: String?): Boolean {
        val next = parts(tag) ?: return false
        val current = parts(TAG_PREFIX + currentName) ?: return false
        val changed = next.indices.firstOrNull { next[it] != current[it] } ?: return false
        return next[changed] > current[changed]
    }

    private fun parts(tag: String) = TAG.matchEntire(tag)?.groupValues?.drop(1)?.map { it.toInt() }

    fun allows(uri: URI, downloading: Boolean, hop: Int): Boolean =
        uri.scheme == "https" && uri.port == -1 && uri.userInfo == null && uri.fragment == null &&
            when {
                !downloading -> uri.toString() == API_URL
                hop == 0 -> uri.host == "github.com"
                else -> uri.host == "release-assets.githubusercontent.com" || uri.host == "objects.githubusercontent.com"
            }
}
