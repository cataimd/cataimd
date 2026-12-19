package com.catnote.notes

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import kotlin.math.roundToInt

/**
 * 录音期间在系统通知 / Android 16 Live Updates 里显示“正在录音”、滚动音量波形和停止按钮。
 * 录音本身仍由 VoiceSession 的 AudioRecord 完成；这里负责前台服务、通知和停止回调，
 * 这样按 Home 后录音仍能继续，并且系统状态栏能看到正在录音。
 */
internal object VoiceRecordingBridge {
    @Volatile var level: Float = 0f
    @Volatile var active: Boolean = false
    @Volatile var stopHandler: (() -> Unit)? = null
}

class VoiceRecordingService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val waveHistory = ArrayDeque<Float>()
    private var startedAt = 0L

    private val tick = object : Runnable {
        override fun run() {
            if (!VoiceRecordingBridge.active) return
            val level = VoiceRecordingBridge.level.coerceIn(0f, 1f)
            waveHistory.addLast(level)
            while (waveHistory.size > WAVE_BARS) waveHistory.removeFirst()
            val waveform = waveformText()
            runCatching {
                val manager = getSystemService(NotificationManager::class.java)
                manager.notify(NOTIFICATION_ID, buildNotification(waveform))
            }
            handler.postDelayed(this, WAVE_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        // 旧版本用的是 IMPORTANCE_LOW，系统/OnePlus 会把它归入静音区，Live Updates 不提升。
        // 换成新的默认重要性通道（旧通道删掉，避免系统继续沿用旧优先级）。
        runCatching { manager.deleteNotificationChannel("voice_recording") }
        val channel = NotificationChannel(
            CHANNEL_ID,
            "录音状态（实时）",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "录音时显示音量波形和停止按钮"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                if (!VoiceRecordingBridge.active) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (startedAt == 0L) startedAt = System.currentTimeMillis()
                val notification = buildNotification(waveformText())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
                handler.removeCallbacks(tick)
                handler.post(tick)
            }

            ACTION_STOP -> {
                val stop = VoiceRecordingBridge.stopHandler
                VoiceRecordingBridge.stopHandler = null
                VoiceRecordingBridge.active = false
                handler.removeCallbacks(tick)
                stop?.invoke()
                stopSelf()
            }

            else -> Unit
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        VoiceRecordingBridge.active = false
        VoiceRecordingBridge.stopHandler = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(waveform: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = Intent(this, VoiceRecordingService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopAction = Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_stat_voice),
            "停止",
            stopPending,
        ).build()

        val manager = getSystemService(NotificationManager::class.java)
        val canPromote = if (Build.VERSION.SDK_INT >= 36) {
            runCatching { manager.canPostPromotedNotifications() }.getOrDefault(false)
        } else {
            false
        }
        val bigBody = if (Build.VERSION.SDK_INT >= 36 && !canPromote) {
            "$waveform\n实时动态未开启，点下方「开启实时动态」"
        } else {
            waveform
        }
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_voice)
            .setContentTitle("正在录音")
            .setContentText(waveform)
            .setStyle(Notification.BigTextStyle().bigText(bigBody))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(true)
            .setWhen(startedAt)
            .setUsesChronometer(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setContentIntent(openPending)
            .addAction(stopAction)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        if (Build.VERSION.SDK_INT >= 36) {
            if (canPromote) {
                requestPromotion(builder)
                builder.setShortCriticalText("录音中")
            } else {
                builder.addAction(promotionSettingsAction())
            }
        }
        return builder.build()
    }

    /** canPostPromotedNotifications 为 false 时，按文档引导用户去开启实时动态。 */
    private fun promotionSettingsAction(): Notification.Action {
        val intent = Intent("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS").apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val pending = PendingIntent.getActivity(
            this,
            2,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_stat_voice),
            "开启实时动态",
            pending,
        ).build()
    }

    /**
     * Live Updates 的“请求提升”在 Android 16 QPR1 才公开成 Builder.setRequestPromotedOngoing；
     * compileSdk 36 的 android.jar 里没有这个方法。这里按 Google 文档记录的两种入口做兼容：
     * 高版本用方法，某些构建只暴露 EXTRA_REQUEST_PROMOTED_ONGOING 时写 extra；
     * 两者都没有时保留普通 ongoing 通知，系统仍按通知结构决定是否提升。
     */
    private fun requestPromotion(builder: Notification.Builder) {
        if (Build.VERSION.SDK_INT < 36) return
        val invoked = runCatching {
            val method = Notification.Builder::class.java.getMethod(
                "setRequestPromotedOngoing",
                java.lang.Boolean.TYPE,
            )
            method.invoke(builder, true)
        }.isSuccess
        if (invoked) return
        val key = runCatching {
            Notification::class.java.getField("EXTRA_REQUEST_PROMOTED_ONGOING").get(null) as? String
        }.getOrNull() ?: return
        builder.addExtras(Bundle().apply { putBoolean(key, true) })
    }

    private fun waveformText(): String {
        val bars = "▁▂▃▄▅▆▇█"
        val history = waveHistory.toList()
        val filled = List((WAVE_BARS - history.size).coerceAtLeast(0)) { 0f } + history
        return filled.joinToString("") { level ->
            val index = (level.coerceIn(0f, 1f) * (bars.length - 1)).roundToInt()
            bars[index].toString()
        }
    }

    companion object {
        const val ACTION_START = "com.catnote.notes.action.START_RECORDING_UI"
        const val ACTION_STOP = "com.catnote.notes.action.STOP_RECORDING"
        private const val CHANNEL_ID = "voice_recording_live"
        private const val NOTIFICATION_ID = 4201
        private const val WAVE_BARS = 14
        private const val WAVE_INTERVAL_MS = 250L

        fun start(context: Context): Boolean {
            VoiceRecordingBridge.active = true
            VoiceRecordingBridge.level = 0f
            return runCatching {
                context.startForegroundService(
                    Intent(context, VoiceRecordingService::class.java).setAction(ACTION_START),
                )
            }.isSuccess.also { ok -> if (!ok) VoiceRecordingBridge.active = false }
        }

        fun stop(context: Context) {
            VoiceRecordingBridge.active = false
            VoiceRecordingBridge.stopHandler = null
            runCatching {
                context.stopService(Intent(context, VoiceRecordingService::class.java))
            }
        }
    }
}
