package jp.camusb.sync

import android.content.Context

enum class Timing(val label: String) {
    IMMEDIATE("即時 (撮影後すぐ)"),
    DELAY("遅延 (最後の変化からN秒後)"),
    ON_USB("USB接続時のみ"),
    MANUAL("手動のみ"),
}

/** 設定。SharedPreferences を直接読み書きする (サービスとUIで共有)。 */
class Settings(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = p.getBoolean("enabled", false)
        set(v) = p.edit().putBoolean("enabled", v).apply()

    /** SAF tree URI (文字列)。未設定は null。 */
    var destUri: String?
        get() = p.getString("destUri", null)
        set(v) = p.edit().putString("destUri", v).apply()

    /** 対象フォルダ。MediaStore の RELATIVE_PATH の前方一致。カンマ/改行区切り。空=全て。 */
    var sourcePaths: String
        get() = p.getString("sourcePaths", "DCIM/Camera/") ?: ""
        set(v) = p.edit().putString("sourcePaths", v).apply()

    var extensions: String
        get() = p.getString("extensions", "jpg,jpeg,heic,heif,dng,png,webp,mp4,mov,mkv") ?: ""
        set(v) = p.edit().putString("extensions", v).apply()

    /** 保存先内のサブフォルダ。SimpleDateFormat 形式 (例 yyyy/MM)。空=直下。 */
    var subPattern: String
        get() = p.getString("subPattern", "yyyy/MM") ?: ""
        set(v) = p.edit().putString("subPattern", v).apply()

    /** true=移動(コピー後に元を削除) false=コピー */
    var move: Boolean
        get() = p.getBoolean("move", false)
        set(v) = p.edit().putBoolean("move", v).apply()

    var timing: Timing
        get() = runCatching { Timing.valueOf(p.getString("timing", null) ?: "") }.getOrDefault(Timing.IMMEDIATE)
        set(v) = p.edit().putString("timing", v.name).apply()

    var delaySec: Int
        get() = p.getInt("delaySec", 30)
        set(v) = p.edit().putInt("delaySec", v.coerceIn(0, 86400)).apply()

    /** 処理済みの最大 MediaStore _ID。-1 は未初期化 (初回は現在の最大IDにして既存分は対象外)。 */
    var lastId: Long
        get() = p.getLong("lastId", -1L)
        set(v) = p.edit().putLong("lastId", v).apply()

    /** 失敗して再試行待ちの _ID。 */
    var retryIds: Set<Long>
        get() = (p.getString("retryIds", "") ?: "").split(',').mapNotNull { it.toLongOrNull() }.toSet()
        set(v) = p.edit().putString("retryIds", v.joinToString(",")).apply()

    fun extSet(): Set<String> =
        extensions.split(',', '\n', ' ').map { it.trim().trimStart('.').lowercase() }.filter { it.isNotEmpty() }.toSet()

    fun pathList(): List<String> =
        sourcePaths.split(',', '\n').map { it.trim().trimStart('/') }.filter { it.isNotEmpty() }
            .map { if (it.endsWith("/")) it else "$it/" }
}
