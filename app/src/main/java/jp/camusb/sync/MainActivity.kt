package jp.camusb.sync

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.documentfile.provider.DocumentFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Surface { Screen() } } }
    }

    @Composable
    private fun Screen() {
        val s = remember { Settings(this) }
        var enabled by remember { mutableStateOf(s.enabled) }
        var destUri by remember { mutableStateOf(s.destUri) }
        var src by remember { mutableStateOf(s.sourcePaths) }
        var exts by remember { mutableStateOf(s.extensions) }
        var sub by remember { mutableStateOf(s.subPattern) }
        var move by remember { mutableStateOf(s.move) }
        var timing by remember { mutableStateOf(s.timing) }
        var delay by remember { mutableStateOf(s.delaySec.toString()) }
        var allFiles by remember { mutableStateOf(Environment.isExternalStorageManager()) }
        val log by AppLog.lines.collectAsState()

        val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
        val treeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
                s.destUri = uri.toString()
                destUri = uri.toString()
            }
        }

        val destName = destUri?.let { u ->
            runCatching { DocumentFile.fromTreeUri(this, Uri.parse(u))?.name }.getOrNull() ?: "(未接続?)"
        } ?: "未設定"
        val preview = runCatching {
            SimpleDateFormat(sub.trim().trim('/'), Locale.US).format(Date())
        }.getOrDefault("パターン不正")

        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("CamUSB", style = MaterialTheme.typography.headlineSmall)

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("自動同期サービス", Modifier.weight(1f))
                Switch(checked = enabled, onCheckedChange = {
                    enabled = it; s.enabled = it
                    if (it) SyncService.start(this@MainActivity) else SyncService.stop(this@MainActivity)
                })
            }

            HorizontalDivider()
            Text("権限", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(onClick = {
                permLauncher.launch(arrayOf(
                    Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.POST_NOTIFICATIONS,
                ))
            }) { Text("メディア/通知の権限を許可") }
            OutlinedButton(onClick = {
                startActivity(
                    Intent(
                        AndroidSettings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:$packageName"),
                    ),
                )
            }) { Text("全ファイルアクセス (移動モードの削除用) " + if (allFiles) "✔" else "未許可") }
            OutlinedButton(onClick = { allFiles = Environment.isExternalStorageManager() }) { Text("権限状態を更新") }

            HorizontalDivider()
            Text("保存先 (USBドライブ内のフォルダ)", style = MaterialTheme.typography.titleMedium)
            Text("現在: $destName")
            Button(onClick = { treeLauncher.launch(null) }) { Text("保存先フォルダを選択") }

            OutlinedTextField(
                value = sub, onValueChange = { sub = it; s.subPattern = it },
                label = { Text("サブフォルダ書式 (空=直下)") },
                supportingText = { Text("例 yyyy/MM, yyyy-MM-dd → 今日: $preview") },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
            )

            HorizontalDivider()
            Text("対象", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = src, onValueChange = { src = it; s.sourcePaths = it },
                label = { Text("元フォルダ (カンマ区切り・空=全て)") },
                supportingText = { Text("例 DCIM/Camera/, Pictures/Screenshots/") },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = exts, onValueChange = { exts = it; s.extensions = it },
                label = { Text("拡張子 (カンマ区切り・空=全て)") },
                modifier = Modifier.fillMaxWidth(),
            )

            HorizontalDivider()
            Text("動作", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (move) "移動 (コピー後に元を削除)" else "コピー (元は残す)", Modifier.weight(1f))
                Switch(checked = move, onCheckedChange = { move = it; s.move = it })
            }
            Text("実行タイミング")
            Timing.entries.forEach { t ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = timing == t, onClick = { timing = t; s.timing = t })
                    Text(t.label)
                }
            }
            if (timing == Timing.DELAY) {
                OutlinedTextField(
                    value = delay,
                    onValueChange = { v -> delay = v.filter { it.isDigit() }.take(5); s.delaySec = delay.toIntOrNull() ?: 0 },
                    label = { Text("遅延秒数") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
            }

            HorizontalDivider()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { SyncService.scanNow(this@MainActivity) }) { Text("今すぐ同期") }
                OutlinedButton(onClick = {
                    SyncEngine.resetToAll(this@MainActivity); SyncService.scanNow(this@MainActivity)
                }) { Text("既存分も全て同期") }
            }
            Text("ログ", style = MaterialTheme.typography.titleMedium)
            Text(log.joinToString("\n"), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        }
    }
}
