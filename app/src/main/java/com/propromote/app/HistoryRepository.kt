package com.propromote.app

import android.content.Context
import android.net.Uri
import androidx.room.*
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

internal fun uid() = UUID.randomUUID().toString()
internal fun encode(parts: List<String>) = JSONArray(parts).toString()
internal fun decode(json: String): List<String> {
    val array = JSONArray(json)
    return List(array.length()) { i ->
        val s = array.get(i)
        require(s is String && s.isNotBlank())
        s
    }
}

@Entity(tableName = "entries")
internal data class Entry(
    @PrimaryKey val id: String, val original: String, val expanded: String,
    val preview: String, val createdAt: Long, val updated: Long,
    val favorite: Boolean = false, val legacy: Boolean = false, val latest: Int = 0
)

@Entity(tableName = "versions", primaryKeys = ["entryId","number"],
    foreignKeys = [ForeignKey(entity = Entry::class, parentColumns = ["id"],
        childColumns = ["entryId"], onDelete = ForeignKey.CASCADE)])
internal data class Version(val entryId: String, val number: Int, val parent: Int,
                            val instruction: String, val parts: String)

internal data class Summary(val id: String, val preview: String, val createdAt: Long, val favorite: Boolean)
internal data class Detail(val entry: Entry, val versions: List<Version>) {
    fun parts(at: Int) = decode(if (at == 0) entry.expanded else versions[at - 1].parts)
}

@Entity(tableName = "draft")
internal data class SavedDraft(@PrimaryKey val id: Int = 1, val data: String)

@Dao
internal interface HistoryDao {
    @Query("""SELECT id, preview, createdAt, favorite FROM entries
        WHERE (:stars = 0 OR favorite = 1) AND (:query = '' OR instr(original,:query) > 0
        OR instr(expanded,:query) > 0 OR EXISTS (SELECT 1 FROM versions WHERE entryId=entries.id
        AND (instr(parts,:query)>0 OR instr(instruction,:query)>0))) ORDER BY updated DESC""")
    fun summaries(query: String, stars: Boolean): Flow<List<Summary>>
    @Query("SELECT * FROM entries WHERE id=:id") fun entry(id: String): Entry?
    @Query("SELECT * FROM versions WHERE entryId=:id ORDER BY number") fun versions(id: String): List<Version>
    @Query("SELECT * FROM versions WHERE entryId=:id AND number=:n") fun version(id: String,n: Int): Version
    @Query("SELECT * FROM entries ORDER BY updated DESC") fun entries(): List<Entry>
    @Insert fun insert(entry: Entry)
    @Insert fun append(version: Version)
    @Query("UPDATE entries SET latest=:n, preview=:preview, updated=:time WHERE id=:id")
    fun update(id: String,n: Int,preview: String,time: Long)
    @Query("UPDATE entries SET favorite = NOT favorite WHERE id=:id") fun star(id: String)
    @Query("DELETE FROM entries WHERE id=:id") fun delete(id: String)
    @Query("SELECT data FROM draft WHERE id = 1") fun draft(): String?
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun save(row: SavedDraft)
}

@Database(entities = [Entry::class,Version::class,SavedDraft::class], version = 1, exportSchema = false)
internal abstract class HistoryDb : RoomDatabase() { abstract fun history(): HistoryDao }

internal object Archive {
    fun parse(array: JSONArray, migrate: Boolean, now: Long): List<Detail> =
        List(array.length()) { i ->
            val value = array.get(i)
            val obj = if (value is String) JSONObject().put("expanded",value).put("legacy",true)
                else array.getJSONObject(i)
            val id = if (migrate) obj.optString("id","legacy-$i").ifBlank { "legacy-$i" } else uid()
            fun content(item: JSONObject, field: String): String {
                val parts = if (item.has("parts")) decode(item.getJSONArray("parts").toString())
                    else segments(item.getString(field))
                require(parts.isNotEmpty())
                return encode(parts)
            }
            val expanded = content(obj,"expanded")
            val revisions = if (obj.has("revisions")) obj.getJSONArray("revisions") else JSONArray()
            val versions = List(revisions.length()) { j ->
                val rev = revisions.getJSONObject(j)
                val parent = rev.optInt("parent",j)
                require(parent in 0..j)
                Version(id,j+1,parent,rev.getString("instruction"),content(rev,"text"))
            }
            val preview = decode(versions.lastOrNull()?.parts ?: expanded).fullText().take(240)
            Detail(Entry(id,obj.optString("original",""),expanded,preview,obj.optLong("createdAt",0L),
                now-i,obj.optBoolean("favorite",false),obj.optBoolean("legacy",false),versions.size),versions)
        }

    fun json(detail: Detail): JSONObject = with(detail.entry) {
        val revisions = JSONArray()
        detail.versions.forEach {
            revisions.put(JSONObject().put("parent",it.parent).put("instruction",it.instruction)
                .put("parts",JSONArray(it.parts)))
        }
        JSONObject().put("original",original).put("parts",JSONArray(expanded))
            .put("createdAt",createdAt).put("favorite",favorite).put("legacy",legacy).put("revisions",revisions)
    }
}

// Synchronous DAO calls are confined to IO by WorkshopViewModel.
internal class HistoryRepository(private val context: Context) {
    private val db = Room.databaseBuilder(context,HistoryDb::class.java,"workshop.db").build()
    val dao = db.history()

    private fun importRows(rows: List<Detail>) {
        db.runInTransaction(Runnable {
            rows.forEach { row ->
                if (dao.entry(row.entry.id) == null) {
                    dao.insert(row.entry)
                    row.versions.forEach(dao::append)
                }
            }
        })
    }

    fun migrate() {
        val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val old = prefs.getString("history",null) ?: return
        importRows(Archive.parse(JSONArray(old),true,System.currentTimeMillis()))
        prefs.edit().remove("history").commit()
    }

    fun saveGeneration(draft: Draft, newParts: List<String>): Draft {
        val time = System.currentTimeMillis()
        val preview = newParts.fullText().take(240)
        val id = draft.id ?: uid()
        val next = db.runInTransaction(java.util.concurrent.Callable {
            val entry = dao.entry(id)
            val number = if (entry == null) 0 else entry.latest + 1
            if (entry == null) {
                dao.insert(Entry(id,draft.input,encode(newParts),preview,time,time))
            } else {
                dao.append(Version(id,number,draft.version,draft.instruction,encode(newParts)))
                dao.update(id,number,preview,time)
            }
            Draft(draft.input,newParts,id = id,version = number,result = number > 0)
                .also { dao.save(SavedDraft(data = it.json())) }
        })
        return next
    }

    fun detail(id: String): Detail = Detail(requireNotNull(dao.entry(id)),dao.versions(id))

    fun export(uri: Uri): Int {
        val entries = dao.entries()
        requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use { w ->
            w.write("[")
            entries.forEachIndexed { i, e ->
                if (i > 0) w.write(",")
                w.write(Archive.json(Detail(e,dao.versions(e.id))).toString())
            }
            w.write("]")
        }
        return entries.size
    }

    fun importFile(uri: Uri): Int {
        val json = requireNotNull(context.contentResolver.openInputStream(uri)).bufferedReader().use { r ->
            val buf = CharArray(8192)
            val s = StringBuilder()
            while (true) {
                val n = r.read(buf)
                if (n < 0) break
                require(s.length + n <= 16 * 1024 * 1024)
                s.append(buf,0,n)
            }
            s.toString()
        }
        val rows = Archive.parse(JSONArray(json),false,System.currentTimeMillis())
        importRows(rows)
        return rows.size
    }

    fun delete(id: String, d: Draft) = db.runInTransaction(Runnable {
        dao.delete(id)
        dao.save(SavedDraft(data = d.json()))
    })
    fun close() = db.close()
}
