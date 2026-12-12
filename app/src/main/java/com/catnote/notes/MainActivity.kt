package com.catnote.notes

/**
 * 应用入口 Activity：只做一件事——把 CatNoteApp 这个 Compose 界面装起来。
 * 崩溃兜底：没接住的异常会写到应用私有目录的 catnote-crash.log。
 * 下次启动时若发现上一次运行崩过，会弹窗把日志展示出来，方便截图反馈。
 */


import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import ui.feice.mochi.utils.mochiEnableEdgeToEdge
import java.io.PrintWriter
import java.io.StringWriter

class MainActivity : ComponentActivity() {

    /** 系统分享进来的文件，交给 Compose 弹「存到分类」。 */
    private var sharedDoc: SharedDoc? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        mochiEnableEdgeToEdge()
        super.onCreate(savedInstanceState)
        installCrashLogger()
        sharedDoc = parseSharedDoc(this, intent)
        if (intent?.action == Intent.ACTION_SEND && sharedDoc == null) {
            android.widget.Toast.makeText(this, "没有读取到这个文件的内容", android.widget.Toast.LENGTH_LONG).show()
        }
        setContent {
            CatNoteApp(sharedDoc) { sharedDoc = null }
        }
        // 等界面起来后再检查上次是否崩过，避免弹窗抢在首帧前
        window.decorView.post { showLastCrashIfAny() }
    }

    // launchMode=singleTask：App 已在后台时再被分享，走这里
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val doc = parseSharedDoc(this, intent)
        if (doc == null) {
            if (intent.action == Intent.ACTION_SEND) {
                android.widget.Toast.makeText(this, "没有读取到这个文件的内容", android.widget.Toast.LENGTH_LONG).show()
            }
            return
        }
        setContent {
            CatNoteApp(doc) { sharedDoc = null }
        }
    }

    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val dir = getExternalFilesDir(null) ?: filesDir
                java.io.File(dir, "catnote-crash.log").appendText("==== crash =====\n${sw}\n\n")
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    private fun showLastCrashIfAny() {
        runCatching {
            val prefs = getSharedPreferences("catnote", MODE_PRIVATE)
            val lastStart = prefs.getLong("lastStart", 0L)
            val now = System.currentTimeMillis()
            prefs.edit().putLong("lastStart", now).apply()

            val dir = getExternalFilesDir(null) ?: filesDir
            val f = java.io.File(dir, "catnote-crash.log")
            if (f.exists() && lastStart > 0 && f.lastModified() > lastStart) {
                val text = f.readText().takeLast(2000)
                android.app.AlertDialog.Builder(this)
                    .setTitle("检测到上次崩溃")
                    .setMessage(if (text.isBlank()) "没有可读的崩溃信息" else text)
                    .setPositiveButton("知道了", null)
                    .show()
            }
        }
    }
}
