package org.fossify.musicplayer.helpers
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

// Создание простого класса-моделя для хранения данных трека
data class RecentTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val coverUri: String // путь к картинке
)

class RecentTracksManager(context: Context) {
    // Создание файла настроек для сохранения
    private val prefs = context.getSharedPreferences("music_history", Context.MODE_PRIVATE)

    // Метод получения списка треков
    fun getRecentTracks(): List<RecentTrack> {
        val jsonString = prefs.getString("tracks", "[]") ?: "[]"
        val jsonArray = JSONArray(jsonString)
        val list = mutableListOf<RecentTrack>()

        for (i in 0 until jsonArray.length()) {
            val item = jsonArray.getJSONObject(i)
            list.add(
                RecentTrack(
                    id = item.getLong("id"),
                    title = item.getString("title"),
                    artist = item.getString("artist"),
                    coverUri = item.getString("coverUri")
                )
            )
        }
        return list
    }

    // Метод добавления нового трека в очередь
    fun addTrack(track: RecentTrack) {
        val currentList = getRecentTracks().toMutableList()

        // 1. Если трек уже есть в списке - удаляем его (чтобы потом поставить на 1 место)
        currentList.removeAll { it.id == track.id }

        // 2. Добавляем трек на самое первое место (индекс 0)
        currentList.add(0, track)

        // 3. Если треков стало больше 6, удаляем самый последний
        if (currentList.size > 6) {
            if (currentList.isNotEmpty()) {
                currentList.removeAt(currentList.lastIndex)
            }
        }

        // 4. Сохраняем обратно в память телефона
        val jsonArray = JSONArray()
        for (t in currentList) {
            val obj = JSONObject()
            obj.put("id", t.id)
            obj.put("title", t.title)
            obj.put("artist", t.artist)
            obj.put("coverUri", t.coverUri)
            jsonArray.put(obj)
        }
        prefs.edit().putString("tracks", jsonArray.toString()).apply()
    }
}

