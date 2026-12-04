package net.neet.zoom.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.neet.zoom.core.model.CustomScene
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 自定义场景只存在这台手机上。每条一行 `id|名称|步骤`，
 * 用 `\n` 拼起来放进一个 key —— 场景数量是个位数，没必要上数据库。
 */
@Singleton
class SceneStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("zoom_scenes", Context.MODE_PRIVATE)
    private val _scenes = MutableStateFlow(read())
    val scenes: StateFlow<List<CustomScene>> = _scenes.asStateFlow()

    fun save(scene: CustomScene) {
        val cur = _scenes.value.toMutableList()
        val at = cur.indexOfFirst { it.id == scene.id }
        if (at >= 0) cur[at] = scene else cur += scene
        persist(cur)
    }

    fun delete(id: String) = persist(_scenes.value.filterNot { it.id == id })

    fun newId(): String = "u" + System.currentTimeMillis().toString(36)

    /** 从镜像补回数据后重新读一遍盘，见 [SettingsMirror]。 */
    fun reload() {
        _scenes.value = read()
    }

    private fun persist(list: List<CustomScene>) {
        prefs.edit().putString(KEY, list.joinToString("\n") { it.serialize() }).apply()
        _scenes.value = list
    }

    private fun read(): List<CustomScene> =
        prefs.getString(KEY, "").orEmpty()
            .split('\n')
            .mapNotNull { if (it.isBlank()) null else CustomScene.parse(it) }

    private companion object {
        const val KEY = "custom"
    }
}
