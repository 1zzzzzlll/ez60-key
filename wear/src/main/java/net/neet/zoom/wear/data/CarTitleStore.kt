package net.neet.zoom.wear.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface CarTitleStore {
    val title: StateFlow<String>
    fun save(title: String)
}

@Singleton
class PrefsCarTitleStore @Inject constructor(@ApplicationContext context: Context) : CarTitleStore {
    private val prefs = context.getSharedPreferences("watch_prefs", Context.MODE_PRIVATE)
    private val _title = MutableStateFlow(prefs.getString(KEY, "").orEmpty())
    override val title: StateFlow<String> = _title.asStateFlow()

    override fun save(title: String) {
        if (title == _title.value) return
        val editor = prefs.edit()
        if (title.isEmpty()) editor.remove(KEY) else editor.putString(KEY, title)
        editor.apply()
        _title.value = title
    }

    private companion object {
        const val KEY = "home_car_title"
    }
}
