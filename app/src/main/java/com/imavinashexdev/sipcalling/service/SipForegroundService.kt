package com.imavinashexdev.sipcalling.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.imavinashexdev.sipcalling.R
import com.imavinashexdev.sipcalling.core.SipManager
import com.imavinashexdev.sipcalling.ui.CallActivity
import com.imavinashexdev.sipcalling.ui.IncomingCallActivity
import com.imavinashexdev.sipcalling.ui.MainActivity

class SipForegroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        acquireLocks()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        val caller = intent?.getStringExtra(EXTRA_CALLER) ?: "SIP Call"
        val identity = intent?.getStringExtra(EXTRA_IDENTITY) ?: "Registered"

        when (action) {
            ACTION_START_REGISTRATION -> {
                val notification = buildRegistrationNotification(identity)
                startForegroundCompat(REGISTRATION_NOTIFICATION_ID, notification, includeMic = false)
            }

            ACTION_START_CALL -> {
                cancelIncomingCallNotification(this)
                val notification = buildCallNotification(caller)
                startForegroundCompat(NOTIFICATION_ID, notification)
            }

            ACTION_STOP_CALL -> {
                cancelIncomingCallNotification(this)
                if (SipManager.isAccountRegistered()) {
                    val notification = buildRegistrationNotification(SipManager.getRegisteredIdentity())
                    startForegroundCompat(REGISTRATION_NOTIFICATION_ID, notification, includeMic = false)
                } else {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }

            ACTION_ACCEPT_CALL -> {
                cancelIncomingCallNotification(this)
                val accepted = SipManager.acceptCall()
                if (accepted) {
                    val notification = buildCallNotification("Active SIP Call")
                    startForegroundCompat(NOTIFICATION_ID, notification)
                    val callIntent = Intent(this, CallActivity::class.java).apply {
                        this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    startActivity(callIntent)
                }
            }

            ACTION_TERMINATE -> {
                cancelIncomingCallNotification(this)
                SipManager.terminateCall()
                if (SipManager.isAccountRegistered()) {
                    val notification = buildRegistrationNotification(SipManager.getRegisteredIdentity())
                    startForegroundCompat(REGISTRATION_NOTIFICATION_ID, notification, includeMic = false)
                } else {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }

        return START_STICKY
    }

    private fun startForegroundCompat(id: Int, notification: Notification, includeMic: Boolean = true) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val type = if (includeMic) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
            }
            startForeground(id, notification, type)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                id,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
            )
        } else {
            startForeground(id, notification)
        }
    }

    private fun buildRegistrationNotification(identity: String): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, REGISTRATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Listening for calls: $identity")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setContentIntent(openAppPendingIntent)
            .build()
    }

    private fun buildCallNotification(callerName: String): Notification {
        val openCallIntent = Intent(this, CallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openCallPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openCallIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val endCallIntent = Intent(this, SipForegroundService::class.java).apply {
            action = ACTION_TERMINATE
        }
        val endCallPendingIntent = PendingIntent.getService(
            this,
            1,
            endCallIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CALL_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle(callerName)
            .setContentText(getString(R.string.notification_active_call))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setContentIntent(openCallPendingIntent)
            .addAction(
                R.drawable.ic_call_end,
                getString(R.string.action_end_call),
                endCallPendingIntent
            )
            .build()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)

            // Registration channel (Low importance for persistent background service)
            val regChannel = NotificationChannel(
                REGISTRATION_CHANNEL_ID,
                "SIP Background Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps SIP connection and registration alive in background"
                setSound(null, null)
                enableVibration(false)
            }
            manager?.createNotificationChannel(regChannel)

            // Call channel (High importance for active calls)
            val callChannel = NotificationChannel(
                CALL_CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setSound(null, null)
                enableVibration(false)
            }
            manager?.createNotificationChannel(callChannel)

            // Incoming call high-priority channel (sound set to null so NotificationManager doesn't overlap with SoundManager ringtone)
            val incomingChannel = NotificationChannel(
                INCOMING_CHANNEL_ID,
                "SIP Incoming Calls",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "High priority channel for incoming SIP calls with full screen notifications"
                setSound(null, null)
                enableVibration(false)
                setBypassDnd(true)
            }
            manager?.createNotificationChannel(incomingChannel)
        }
    }

    private fun acquireLocks() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        wakeLock = powerManager?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "SipCallingApp::CallWakeLock"
        )?.apply {
            setReferenceCounted(false)
            acquire(24 * 60 * 60 * 1000L) // 24 hours max timeout for background service
        }

        val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val wifiMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
            @Suppress("DEPRECATION")
            WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        wifiLock = wifiManager?.createWifiLock(
            wifiMode,
            "SipCallingApp::CallWifiLock"
        )?.apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseLocks() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
            if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        releaseLocks()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val REGISTRATION_CHANNEL_ID = "sip_registration_channel"
        const val CALL_CHANNEL_ID = "sip_call_foreground_channel"
        const val INCOMING_CHANNEL_ID = "sip_incoming_call_channel_v4"

        const val REGISTRATION_NOTIFICATION_ID = 1000
        const val NOTIFICATION_ID = 1001
        const val INCOMING_NOTIFICATION_ID = 1002

        const val ACTION_START_REGISTRATION = "com.imavinashexdev.sipcalling.START_REGISTRATION"
        const val ACTION_START_CALL = "com.imavinashexdev.sipcalling.START_CALL"
        const val ACTION_STOP_CALL = "com.imavinashexdev.sipcalling.STOP_CALL"
        const val ACTION_ACCEPT_CALL = "com.imavinashexdev.sipcalling.ACCEPT_CALL"
        const val ACTION_TERMINATE = "com.imavinashexdev.sipcalling.TERMINATE"

        const val EXTRA_CALLER = "EXTRA_CALLER"
        const val EXTRA_IDENTITY = "EXTRA_IDENTITY"

        fun showIncomingCallNotification(context: Context, callerName: String, callerUri: String) {
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

            val fullScreenIntent = Intent(context, IncomingCallActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("CALLER_NAME", callerName)
                putExtra("CALLER_URI", callerUri)
            }
            val fullScreenPendingIntent = PendingIntent.getActivity(
                context,
                200,
                fullScreenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val acceptIntent = Intent(context, SipForegroundService::class.java).apply {
                action = ACTION_ACCEPT_CALL
            }
            val acceptPendingIntent = PendingIntent.getService(
                context,
                201,
                acceptIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val declineIntent = Intent(context, SipForegroundService::class.java).apply {
                action = ACTION_TERMINATE
            }
            val declinePendingIntent = PendingIntent.getService(
                context,
                202,
                declineIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, INCOMING_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_call)
                .setContentTitle("Incoming SIP Call")
                .setContentText(callerName)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setFullScreenIntent(fullScreenPendingIntent, true)
                .setOngoing(true)
                .setAutoCancel(false)
                .setContentIntent(fullScreenPendingIntent)
                .addAction(R.drawable.ic_call, "Accept", acceptPendingIntent)
                .addAction(R.drawable.ic_call_end, "Decline", declinePendingIntent)
                .build()

            notificationManager?.notify(INCOMING_NOTIFICATION_ID, notification)
        }

        fun cancelIncomingCallNotification(context: Context) {
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            notificationManager?.cancel(INCOMING_NOTIFICATION_ID)
        }
    }
}
