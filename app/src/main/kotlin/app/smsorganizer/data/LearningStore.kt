package app.smsorganizer.data

import android.content.Context
import app.smsorganizer.domain.LearnedModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Keeps what the AI learned from your moves in one small private file (no database change needed). */
class LearningStore(ctx: Context) {
    private val file = File(ctx.filesDir, "learned_model.tsv")
    private val lock = Mutex()
    private var cached: LearnedModel? = null

    private fun load(): LearnedModel = cached ?: (try { if (file.exists()) LearnedModel.parse(file.readText()) else LearnedModel() } catch (_: Exception) { LearnedModel() }).also { cached = it }

    suspend fun model(): LearnedModel = lock.withLock { load() }

    suspend fun train(categoryId: String, items: List<Pair<String, String>>) = lock.withLock {
        val m = load()
        for ((sender, body) in items) m.train(categoryId, sender, body)
        save(m)
    }

    suspend fun dropCategory(id: String) = lock.withLock { val m = load(); m.dropCategory(id); save(m) }

    suspend fun clear() = lock.withLock { load().forget(); save(cached!!) }

    private suspend fun save(m: LearnedModel) = withContext(Dispatchers.IO) {
        try { val tmp = File(file.parentFile, file.name + ".tmp"); tmp.writeText(m.serialize()); tmp.renameTo(file) } catch (_: Exception) {}
    }
}
