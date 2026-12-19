package com.catnote.notes

/**
 * 应用入口 Activity：只做一件事——把 CatNoteApp 这个 Compose 界面装起来。
 * 崩溃兜底：没接住的异常会写到应用私有目录的 catnote-crash.log。
 * 下次启动时若发现上一次运行崩过，会弹窗把日志展示出来，方便截图反馈。
 */


import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.activity.compose.setContent
import ui.feice.mochi.utils.mochiEnableEdgeToEdge
import java.io.PrintWriter
import java.io.StringWriter

class MainActivity : ComponentActivity() {

    /** 系统分享进来的文件，交给 Compose 弹「存到分类」。 */
    private var sharedDoc: SharedDoc? = null

    @OptIn(ExperimentalFoundationApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        // 启动页的圆弧加载动画结束后直接移除启动画面，跳过系统/OEM 的退场
        // 图标动画，避免进入主界面前再闪一下旧的方形应用图标。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { provider -> provider.remove() }
        }
        // Compose 1.10 默认走新的系统上下文菜单通路，会绕过正文自定义的 LocalTextToolbar；
        // 关闭后正文长按由 Mochi 横向菜单接管，其余输入框仍回落到系统自带菜单。
        ComposeFoundationFlags.isNewContextMenuEnabled = false
        mochiEnableEdgeToEdge()
        super.onCreate(savedInstanceState)
        installCrashLogger()
        consumeWidgetIntent(intent)
        sharedDoc = parseSharedDoc(this, intent)
        if (intent?.action == Intent.ACTION_SEND && sharedDoc == null) {
            android.widget.Toast.makeText(this, "没有读取到这个文件的内容", android.widget.Toast.LENGTH_LONG).show()
        }
        setContent {
            CatNoteLaunchHost {
                CatNoteApp(sharedDoc) { sharedDoc = null }
            }
        }
        // 等界面起来后再检查上次是否崩过，避免弹窗抢在首帧前
        window.decorView.post { showLastCrashIfAny() }
    }

    // launchMode=singleTask：App 已在后台时再被分享，走这里
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (consumeWidgetIntent(intent)) return
        val doc = parseSharedDoc(this, intent)
        if (doc == null) {
            if (intent.action == Intent.ACTION_SEND) {
                android.widget.Toast.makeText(this, "没有读取到这个文件的内容", android.widget.Toast.LENGTH_LONG).show()
            }
            return
        }
        setContent {
            CatNoteLaunchHost {
                CatNoteApp(doc) { sharedDoc = null }
            }
        }
    }

    private fun consumeWidgetIntent(intent: Intent?): Boolean {
        val action = intent?.getStringExtra(EXTRA_WIDGET_ACTION) ?: return false
        WidgetRequestState.submit(action)
        return true
    }

    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val dir = getExternalFilesDir(null) ?: filesDir
                java.io.File(dir, "catnote-crash.log").appendText("==== crash ====\n${sw}\n\n")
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
