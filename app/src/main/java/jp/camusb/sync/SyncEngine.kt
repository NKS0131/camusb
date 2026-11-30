package jp.camusb.sync

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns as C
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** MediaStore の新規ファイルを SAF の保存先へコピー(or 移動)する。 */
object SyncEngine {
    private val mutex = Mutex()
    private val filesUri: Uri = MediaStore.Files.getContentUri("external")

    private class Item(
        val id: Long, val name: String, val relPath: String, val size: Long,
        val mime: String?, val dateMs: Long,
    ) {
        val uri: Uri get() = ContentUris.withAppendedId(filesUri, id)
    }

    fun destRoot(ctx: Context, s: Settings = Settings(ctx)): DocumentFile? {
        val u = s.destUri ?: return null
        return try {
            DocumentFile.fromTreeUri(ctx, Uri.parse(u))?.takeIf { it.exists() && it.canWrite() }
        } catch (_: Exception) {
            null
        }
    }

    /** 現在の最大 _ID (画像/動画)。 */
    private fun maxId(ctx: Context): Long {
        val args = android.os.Bundle().apply {
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, "${C.MEDIA_TYPE} IN (1,3)")
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SORT_ORDER, C._ID + " DESC")
            putInt(android.content.ContentResolver.QUERY_ARG_LIMIT, 1)
        }
        return ctx.contentResolver.query(filesUri, arrayOf(C._ID), args, null)
            ?.use { if (it.moveToFirst()) it.getLong(0) else 0L } ?: 0L
    }

    /** 既存分も対象にするため基準を 0 に戻す。 */
    fun resetToAll(ctx: Context) {
        Settings(ctx).lastId = 0L
    }

    /** @return コピーした件数。保存先なし等で処理できなければ -1。 */
    suspend fun scan(ctx: Context): Int = mutex.withLock {
        val s = Settings(ctx)
        val dest = destRoot(ctx, s)
        if (dest == null) {
            AppLog.i("保存先が未設定、または未接続")
            return -1
        }
        if (s.lastId < 0) {
            s.lastId = maxId(ctx)
            AppLog.i("初回: 既存分は対象外にして基準ID=${s.lastId}")
        }

        val exts = s.extSet()
        val paths = s.pathList()
        val retry = s.retryIds
        val last = s.lastId

        val items = ArrayList<Item>()
        var maxSeen = last
        val retrySql = if (retry.isEmpty()) "" else " OR ${C._ID} IN (${retry.joinToString(",")})"
        ctx.contentResolver.query(
            filesUri,
            arrayOf(C._ID, C.DISPLAY_NAME, C.RELATIVE_PATH, C.SIZE, C.MIME_TYPE, C.DATE_TAKEN, C.DATE_ADDED),
            "${C.MEDIA_TYPE} IN (1,3) AND ${C.IS_PENDING}=0 AND (${C._ID} > ?$retrySql)",
            arrayOf(last.toString()),
            "${C._ID} ASC",
        )?.use { q ->
            while (q.moveToNext()) {
                val id = q.getLong(0)
                if (id > maxSeen) maxSeen = id
                val name = q.getString(1) ?: continue
                val rel = q.getString(2) ?: ""
                val ext = name.substringAfterLast('.', "").lowercase()
                if (exts.isNotEmpty() && ext !in exts) continue
                if (paths.isNotEmpty() && paths.none { rel.startsWith(it, ignoreCase = true) }) continue
                val taken = q.getLong(5)
                val added = q.getLong(6) * 1000
                items += Item(id, name, rel, q.getLong(3), q.getString(4), if (taken > 0) taken else added)
            }
        }

        val dirCache = HashMap<String, DocumentFile>()
        val failed = HashSet<Long>()
        var copied = 0
        for (it in items) {
            try {
                if (copyOne(ctx, s, dest, dirCache, it)) copied++
            } catch (t: Throwable) {
                AppLog.e("失敗 ${it.name}", t)
                failed += it.id
            }
        }
        s.retryIds = failed
        s.lastId = maxSeen
        if (items.isNotEmpty()) AppLog.i("完了: 対象${items.size}件 コピー${copied}件 失敗${failed.size}件")
        return copied
    }

    private fun subDir(s: Settings, dateMs: Long): String {
        val pat = s.subPattern.trim().trim('/')
        if (pat.isEmpty()) return ""
        return try {
            SimpleDateFormat(pat, Locale.US).format(Date(dateMs))
        } catch (_: Exception) {
            ""
        }
    }

    private fun ensureDir(root: DocumentFile, path: String, cache: HashMap<String, DocumentFile>): DocumentFile {
        if (path.isEmpty()) return root
        cache[path]?.let { return it }
        var cur = root
        var acc = ""
        for (seg in path.split('/').filter { it.isNotEmpty() }) {
            acc = if (acc.isEmpty()) seg else "$acc/$seg"
            cur = cache[acc] ?: (cur.findFile(seg)?.takeIf { it.isDirectory } ?: cur.createDirectory(seg)
                ?: error("フォルダ作成失敗: $acc")).also { cache[acc] = it }
        }
        return cur
    }

    private fun uniqueName(dir: DocumentFile, name: String): String {
        if (dir.findFile(name) == null) return name
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "")
        var n = 1
        while (true) {
            val cand = if (ext.isEmpty()) "${base}_$n" else "${base}_$n.$ext"
            if (dir.findFile(cand) == null) return cand
            n++
        }
    }

    /** @return 実際にコピーしたら true (同名同サイズで既存ならスキップして false)。 */
    private fun copyOne(
        ctx: Context, s: Settings, root: DocumentFile, cache: HashMap<String, DocumentFile>, it: Item,
    ): Boolean {
        val dir = ensureDir(root, subDir(s, it.dateMs), cache)
        val existing = dir.findFile(it.name)
        var copied = false
        if (existing != null && existing.isFile && existing.length() == it.size && it.size > 0) {
            AppLog.i("既存のためスキップ ${it.name}")
        } else {
            val name = uniqueName(dir, it.name)
            val doc = dir.createFile(it.mime ?: "application/octet-stream", name)
                ?: error("ファイル作成失敗 $name")
            try {
                ctx.contentResolver.openInputStream(it.uri).use { inp ->
                    requireNotNull(inp) { "読み取り不可" }
                    ctx.contentResolver.openOutputStream(doc.uri, "w").use { out ->
                        requireNotNull(out) { "書き込み不可" }
                        inp.copyTo(out, 256 * 1024)
                        out.flush()
                    }
                }
                val len = doc.length()
                if (it.size > 0 && len != it.size) error("サイズ不一致 src=${it.size} dst=$len")
            } catch (t: Throwable) {
                runCatching { doc.delete() }
                throw t
            }
            AppLog.i("コピー ${it.relPath}${it.name} → ${subDir(s, it.dateMs)}/${doc.name}")
            copied = true
        }
        if (s.move) {
            try {
                val rows = ctx.contentResolver.delete(it.uri, null, null)
                if (rows > 0) AppLog.i("元ファイル削除 ${it.name}") else AppLog.e("元ファイル削除0件 ${it.name}")
            } catch (t: SecurityException) {
                AppLog.e("元ファイル削除不可 (全ファイルアクセス権限が必要): ${it.name}")
            }
        }
        return copied
    }
}
