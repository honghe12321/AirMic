package com.yexinghe.pocketktv

import android.content.Context
import android.net.ConnectivityManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import java.net.Inet4Address
import java.util.concurrent.ConcurrentHashMap

private const val TYPE = "_pocketktv._tcp."

internal fun localIp(context: Context): String {
    val cm=context.getSystemService(ConnectivityManager::class.java)
    return cm.getLinkProperties(cm.activeNetwork)?.linkAddresses
        ?.firstOrNull { it.address is Inet4Address }?.address?.hostAddress ?: "无 IPv4 网络"
}

internal fun advertise(context: Context, failed: () -> Unit): AutoCloseable {
    val nsd=context.getSystemService(NsdManager::class.java)
    val listener=object : NsdManager.RegistrationListener {
        override fun onRegistrationFailed(info:NsdServiceInfo, code:Int) = failed()
        override fun onUnregistrationFailed(info:NsdServiceInfo, code:Int) { Log.w("PocketKTV","mDNS stop $code") }
        override fun onServiceRegistered(info:NsdServiceInfo) = Unit
        override fun onServiceUnregistered(info:NsdServiceInfo) = Unit
    }
    val info=NsdServiceInfo().apply {
        serviceName="PocketKTV · ${Build.MODEL}"
        serviceType=TYPE
        port=PORT
    }
    nsd.registerService(info,NsdManager.PROTOCOL_DNS_SD,listener)
    return AutoCloseable { runCatching { nsd.unregisterService(listener) }.onFailure { Log.w("PocketKTV","mDNS",it) } }
}

class Discovery(context: Context, private val changed: (Map<String,String>) -> Unit) :
    NsdManager.DiscoveryListener, AutoCloseable {
    private val nsd=context.getSystemService(NsdManager::class.java)
    private val executor=context.mainExecutor
    private val found=ConcurrentHashMap<String,String>()
    private val watchers=ConcurrentHashMap<String,NsdManager.ServiceInfoCallback>()
    @Volatile private var closed=false

    fun start() {
        runCatching { nsd.discoverServices(TYPE,NsdManager.PROTOCOL_DNS_SD,this) }
            .onFailure { Log.w("PocketKTV","mDNS unavailable",it) }
    }
    override fun onDiscoveryStarted(type:String) = Unit
    override fun onDiscoveryStopped(type:String) = Unit
    override fun onStartDiscoveryFailed(type:String,code:Int) { Log.w("PocketKTV","Discovery $code") }
    override fun onStopDiscoveryFailed(type:String,code:Int) { Log.w("PocketKTV","Stop discovery $code") }

    @Suppress("DEPRECATION")
    private fun resolved(info:NsdServiceInfo) {
        val address = if (Build.VERSION.SDK_INT>=34) info.hostAddresses.firstOrNull { it is Inet4Address }
            else info.host as? Inet4Address
        if (!closed && info.port==PORT && address!=null) {
            found[info.serviceName]=address.hostAddress ?: return
            executor.execute { if (!closed) changed(found.toMap()) }
        }
    }
    @Suppress("DEPRECATION")
    override fun onServiceFound(info:NsdServiceInfo) {
        if (closed || !info.serviceName.startsWith("PocketKTV")) return
        if (Build.VERSION.SDK_INT>=34) {
            executor.execute {
                if (closed || watchers.containsKey(info.serviceName)) return@execute
                val listener=object : NsdManager.ServiceInfoCallback {
                    override fun onServiceInfoCallbackRegistrationFailed(code:Int) { watchers.remove(info.serviceName) }
                    override fun onServiceUpdated(serviceInfo:NsdServiceInfo) = resolved(serviceInfo)
                    override fun onServiceLost() { this@Discovery.onServiceLost(info) }
                    override fun onServiceInfoCallbackUnregistered() = Unit
                }
                watchers[info.serviceName]=listener
                runCatching { nsd.registerServiceInfoCallback(info,executor,listener) }
                    .onFailure { Log.w("PocketKTV","Resolve",it) }
            }
        } else {
            nsd.resolveService(info,object:NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo:NsdServiceInfo,code:Int) { Log.w("PocketKTV","Resolve $code") }
                override fun onServiceResolved(serviceInfo:NsdServiceInfo) = resolved(serviceInfo)
            })
        }
    }
    override fun onServiceLost(info:NsdServiceInfo) {
        found.remove(info.serviceName)
        executor.execute {
            if (Build.VERSION.SDK_INT>=34) watchers.remove(info.serviceName)?.let {
                runCatching { nsd.unregisterServiceInfoCallback(it) }
            }
            if (!closed) changed(found.toMap())
        }
    }
    override fun close() {
        closed=true
        runCatching { nsd.stopServiceDiscovery(this) }.onFailure { Log.w("PocketKTV","Discovery stop",it) }
        if (Build.VERSION.SDK_INT>=34) watchers.values.forEach { runCatching { nsd.unregisterServiceInfoCallback(it) } }
        watchers.clear()
    }
}
