package net.neet.zoom.ui.nav

enum class Tab { Car, Scene, Energy, Me }

/**
 * 场景 Tab 暂时下线：本车能编排的远控太少，又没有自动触发，手动宏省不了几步。
 * 场景页、编辑器和执行链都还在，改回 true 就恢复入口。
 */
const val SCENES_ENABLED = false

sealed interface Route {
    data object Login : Route
    data class Main(val tab: Tab) : Route
    data object Climate : Route
    data object ControlAll : Route
    data object Guard : Route
    data object Settings : Route
    data object Notify : Route
    data object Trips : Route
    data object Report : Route
    data object Ota : Route
    data object MemberDay : Route
    data class MemberDayDetail(val activityId: String) : Route

    /** 已下到缓存的 PDF，[path] 是本机绝对路径。 */
    data class Pdf(val path: String, val title: String) : Route

    /** `sceneId` 为空表示新建。 */
    data class SceneEditor(val sceneId: String = "") : Route
}

class ZoomNavigator {
    var current: Route = Route.Login
        private set
    var motion: NavMotion = NavMotion.Replace
        private set
    private val stack = ArrayDeque<Route>()
    var onChange: () -> Unit = {}

    val hasBack: Boolean get() = stack.isNotEmpty()

    fun go(route: Route) {
        if (route == current) return
        motion = NavMotion.Push
        stack.addLast(current)
        current = route
        onChange()
    }

    fun tab(tab: Tab, motion: NavMotion = NavMotion.Tab) {
        this.motion = motion
        stack.clear()
        current = Route.Main(tab)
        onChange()
    }

    fun back(): Boolean {
        val prev = stack.removeLastOrNull() ?: return false
        motion = NavMotion.Back
        current = prev
        onChange()
        return true
    }

    fun loginDone() = tab(Tab.Car, NavMotion.Replace)

    fun logout() {
        motion = NavMotion.Replace
        stack.clear()
        current = Route.Login
        onChange()
    }

    val showTabs: Boolean get() = current is Route.Main
}
