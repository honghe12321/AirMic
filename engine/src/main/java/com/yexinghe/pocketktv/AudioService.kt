package com.yexinghe.pocketktv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicBoolean

private const val CHANNEL = "live_audio"

fun AudioDeviceInfo.description(): String {
    val kind = when(type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "内置扬声器"
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "内置麦克风"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER -> "蓝牙 · 可能增加延迟"
        AudioDeviceInfo.TYPE_HDMI_ARC -> "HDMI ARC"
        AudioDeviceInfo.TYPE_HDMI_EARC -> "HDMI eARC"
        AudioDeviceInfo.TYPE_HDMI -> "HDMI"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> "有线耳机"
        AudioDeviceInfo.TYPE_LINE_ANALOG -> "模拟线路"
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "USB"
        else -> "设备 $type"
    }
    return "$kind · $productName (#$id)"
}

class AudioService : Service() {
    companion object {
        private val state = MutableStateFlow(SessionState())
        val ui = state.asStateFlow()
    }
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var engine: Engine
    private lateinit var session: TransportSession
    private var job: Job? = null
    private var wake: PowerManager.WakeLock? = null
    private val routeChanged = AtomicBoolean()
    private val devices=object: AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) { routeChanged.set(true) }
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) { routeChanged.set(true) }
    }
    override fun onBind(intent:Intent?) = null

    private fun notification(isReceiver: Boolean): Notification {
        val flags=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open=packageManager.getLaunchIntentForPackage(packageName)
        val builder=Notification.Builder(this,CHANNEL)
            .setSmallIcon(R.drawable.ic_mic).setOngoing(true).setOnlyAlertOnce(true)
            .setContentTitle(if (isReceiver) "PocketKTV · 接收人声" else "PocketKTV · 无线麦克风")
            .setContentText(if (state.value.mix.mute) "已静音" else "点按返回控制台")
            .setCategory(Notification.CATEGORY_SERVICE)
        if (open!=null) builder.setContentIntent(PendingIntent.getActivity(this,0,open,flags))
        if (Build.VERSION.SDK_INT>=31) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        fun action(name:String,cmd:String) {
            builder.addAction(Notification.Action.Builder(null,name,PendingIntent.getService(
                this,0,control(cmd),flags)).build())
        }
        action(if (state.value.mix.mute) "取消静音" else "静音",MUTE)
        action("停止",STOP)
        return builder.build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val arg=intent?.getIntExtra("arg",-1) ?: -1
        if (intent?.action==START && job==null) {
            val config = intent.audioConfig() ?: run {
                stopSelf(startId)
                return START_NOT_STICKY
            }
            try { begin(config) } catch(e:Exception) {
                state.value=SessionState(Phase.ERROR,e.message ?: "启动服务失败",role=config.role)
                stopSelf()
            }
        } else if (job == null) stopSelf()
        else when (intent?.action) {
            STOP -> stop()
            KICK -> scope.launch { session.disconnect(arg) }
            COMMAND -> scope.launch { engine.command(arg) }
            MUTE, MIX -> {
                val before=state.value.mix.mute
                state.update { s ->
                    if (intent.action==MUTE) s.copy(mix=s.mix.copy(mute=!s.mix.mute))
                    else {
                        val mix=Mix(intent.getIntExtra("db",-6),intent.getBooleanExtra("mute",false),
                            intent.getIntExtra("effect",0),intent.getBooleanExtra("gate",false))
                        if (arg<0) s.copy(mix=mix)
                        else s.copy(tracks=s.tracks.mapIndexed { i,t -> if(i==arg) t?.copy(mix=mix) else t })
                    }
                }
                scope.launch { session.controls() }
                if (before!=state.value.mix.mute)
                    getSystemService(NotificationManager::class.java).notify(8,notification(session.config.isReceiver))
            }
        }
        return START_NOT_STICKY
    }

    private fun begin(c: Config) {
        state.value=SessionState(phase=Phase.OPENING,role=c.role,mix=Mix(db=if(c.isReceiver) -6 else 0))
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL,"实时音频",NotificationManager.IMPORTANCE_LOW))
        when {
            c.isReceiver -> startForeground(8,notification(c.isReceiver),ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            Build.VERSION.SDK_INT>=30 -> startForeground(8,notification(c.isReceiver),ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else -> startForeground(8,notification(c.isReceiver))
        }
        wake=getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,
            "PocketKTV:audio").also { it.setReferenceCounted(false); it.acquire(30*60*1000L) }
        val am=getSystemService(AudioManager::class.java)
        am.registerAudioDeviceCallback(devices,null)
        engine=Engine(c)
        session=TransportSession(this,c,engine,state)
        job=scope.launch {
            var error: String?=null
            var ad: AutoCloseable?=null
            try {
                if (c.isReceiver) {
                    engine.open()
                    session.controls()
                    fun failed() { state.update { it.copy(note="自动发现不可用，请使用 IP 地址") } }
                    if (!c.bluetooth) ad=runCatching { advertise(this@AudioService,::failed) }.onFailure { failed() }.getOrNull()
                }
                coroutineScope {
                    launch { monitor(am,c.isReceiver) }
                    session.run()
                }
            } catch (e: Exception) {
                if (isActive && e !is CancellationException) {
                    error=e.message ?: e.javaClass.simpleName
                    Log.e("PocketKTV","Session failed",e)
                }
            } finally {
                session.stop()
                engine.close()
                ad?.close()
                withContext(NonCancellable + Dispatchers.Main) {
                    release()
                    state.value=if (error==null) SessionState() else SessionState(Phase.ERROR,error,role=c.role)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    job=null
                    stopSelf()
                }
            }
        }
    }

    private suspend fun monitor(am: AudioManager,isReceiver: Boolean) {
        val start=nowUs()
        var renewed = start
        var lastTicks=-1
        var stagnant=0
        var deviceId=-1
        var route=""
        var lastCheck=0L
        var attempts=0
        while (currentCoroutineContext().isActive) {
            delay(200)
            val a=engine.stats()
            if (a==null) {
                if (state.value.audio.isNotEmpty()) state.update { it.copy(audio=emptyList(),route="",sentPps=0) }
                continue
            }
            val now=nowUs()
            if (now-renewed>=20*60*1000000L) {
                wake?.acquire(30*60*1000L)
                renewed=now
            }
            val changed=routeChanged.getAndSet(false)
            stagnant=if (a[15]==lastTicks) stagnant+1 else 0
            lastTicks=a[15]
            if (a[10]!=0 || stagnant>=8 || (changed && deviceId>=0 && now-start>1000000)) {
                check(++attempts<=4) { "音频路由无法恢复，请重新启动" }
                session.reopen()
                deviceId=-1
                stagnant=0
                continue
            }
            if (stagnant==0) attempts=0
            if (deviceId!=a[3] || now-lastCheck>2000000) {
                deviceId=a[3]
                val kind=if (isReceiver) AudioManager.GET_DEVICES_OUTPUTS else AudioManager.GET_DEVICES_INPUTS
                route=am.getDevices(kind).firstOrNull { it.id==deviceId }?.description() ?: "系统未报告设备 (#$deviceId)"
                if(isReceiver) state.update { it.copy(host=if (session.config.bluetooth) "蓝牙 · Opus" else localIp(this)) }
                lastCheck=now
            }
            session.refresh(a)
            state.update { it.copy(audio=a.take(16),route=route,seconds=(now-start)/1000000) }
        }
    }

    override fun dump(fd: java.io.FileDescriptor, writer: java.io.PrintWriter, args: Array<out String>) {
        val s=state.value
        val a=s.audio
        if (a.size<16) { writer.println("PocketKTV ${s.phase}"); return }
        // Machine-readable snapshot. Omit addresses, names, pairing codes and all keys.
        writer.println("PKTV " + listOf(s.seconds,s.phase,a[0],a[1],a[2],a[3],a[4],a[5],a[6],a[7],
            a[8],a[9],a[11],a[12],a[13],a[15],s.reopens,s.rttUs,s.sentPps,s.received).joinToString(","))
        s.tracks.forEachIndexed { i,t ->
            if(t!=null) writer.println("MIC " + (listOf(i,t.pps,t.packets,t.rttUs)+t.info).joinToString(","))
        }
    }

    private fun stop() {
        state.update { it.copy(phase=Phase.STOPPING) }
        job?.cancel()
        if (::session.isInitialized) scope.launch {
            engine.close()
            session.stop()
        }
    }
    private fun release() {
        getSystemService(AudioManager::class.java).unregisterAudioDeviceCallback(devices)
        wake?.let { if (it.isHeld) it.release() }
        wake=null
    }
    override fun onDestroy() {
        if (job!=null) {
            job?.cancel()
            // A cancelled scope cannot dispatch a final socket close on its own.
            if (::session.isInitialized) session.stop()
        }
        release()
        scope.cancel()
        super.onDestroy()
    }
}
