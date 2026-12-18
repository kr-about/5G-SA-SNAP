package com.kr5gsa.snap

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

/**
 * Reads the active network with ConnectivityManager + TelephonyManager and classifies it as
 * 5G SA (단독모드: NR data network / NR Advanced) / 5G NSA (범용모드 · LTE 겸용: NR on an LTE anchor) / LTE / Wi-Fi.
 *
 * On Android 11+ (API 30+), TelephonyManager.dataNetworkType often still reports LTE while the
 * device is on 5G NSA. The reliable signal is TelephonyDisplayInfo.overrideNetworkType, which is
 * delivered by TelephonyCallback.DisplayInfoListener (API 31+) or
 * PhoneStateListener.LISTEN_DISPLAY_INFO_CHANGED (API 30). [start] registers the listener and
 * keeps the latest value in [lastDisplayInfo]; [snapshot] reads it.
 */
object NetworkMonitor {

    data class Snapshot(
        val badge: String,      // HUD badge: "5G SA 단독모드" / "5G NSA 범용모드" / "LTE" / "Wi-Fi"
        val title: String,      // card headline
        val detail: String,     // card detail line
        val is5g: Boolean,
        val isSa: Boolean,
        val isCellular: Boolean
    )

    @Volatile
    private var lastDisplayInfo: TelephonyDisplayInfo? = null

    private var telephonyCallback: Any? = null   // TelephonyCallback on API 31+
    private var phoneStateListener: Any? = null  // PhoneStateListener on API 30
    private var registeredTm: TelephonyManager? = null
    private var onDisplayInfoChanged: (() -> Unit)? = null

    /**
     * Registers the display-info listener (needs READ_PHONE_STATE). Safe to call repeatedly.
     * [onDisplayInfoChanged] is invoked on the main thread whenever the network display changes.
     */
    fun start(context: Context, onDisplayInfoChanged: () -> Unit) {
        this.onDisplayInfoChanged = onDisplayInfoChanged
        if (registeredTm != null) return

        val app = context.applicationContext
        val hasPermission = ContextCompat.checkSelfPermission(
            app, Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPermission) return

        val tm = app.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val callback = object : TelephonyCallback(), TelephonyCallback.DisplayInfoListener {
                    override fun onDisplayInfoChanged(telephonyDisplayInfo: TelephonyDisplayInfo) {
                        lastDisplayInfo = telephonyDisplayInfo
                        this@NetworkMonitor.onDisplayInfoChanged?.invoke()
                    }
                }
                tm.registerTelephonyCallback(ContextCompat.getMainExecutor(app), callback)
                telephonyCallback = callback
                registeredTm = tm
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                @Suppress("DEPRECATION")
                val listener = object : PhoneStateListener() {
                    override fun onDisplayInfoChanged(telephonyDisplayInfo: TelephonyDisplayInfo) {
                        lastDisplayInfo = telephonyDisplayInfo
                        this@NetworkMonitor.onDisplayInfoChanged?.invoke()
                    }
                }
                @Suppress("DEPRECATION")
                tm.listen(listener, PhoneStateListener.LISTEN_DISPLAY_INFO_CHANGED)
                phoneStateListener = listener
                registeredTm = tm
            }
        } catch (t: Throwable) {
            // Permission revoked or vendor restriction: snapshot() falls back to dataNetworkType / ServiceState.
            telephonyCallback = null
            phoneStateListener = null
            registeredTm = null
        }
    }

    fun stop() {
        val tm = registeredTm
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (telephonyCallback as? TelephonyCallback)?.let { tm?.unregisterTelephonyCallback(it) }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                @Suppress("DEPRECATION")
                (phoneStateListener as? PhoneStateListener)?.let {
                    tm?.listen(it, PhoneStateListener.LISTEN_NONE)
                }
            }
        } catch (t: Throwable) {
            // ignore
        }
        telephonyCallback = null
        phoneStateListener = null
        registeredTm = null
    }

    fun snapshot(context: Context): Snapshot {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        val network = cm?.activeNetwork
        val caps = if (cm != null && network != null) cm.getNetworkCapabilities(network) else null

        val carrier = try {
            val name = tm?.networkOperatorName?.trim().orEmpty()
            if (name.isNotEmpty()) name else tm?.simOperatorName?.trim().orEmpty().ifEmpty { "이동통신" }
        } catch (t: Throwable) {
            "이동통신"
        }

        if (caps == null) {
            return Snapshot(
                "오프라인", "네트워크 없음",
                "활성 네트워크를 찾지 못했습니다. Wi-Fi 또는 모바일 데이터를 확인해 주세요.",
                false, false, false
            )
        }

        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            return Snapshot(
                "Wi-Fi", "Wi-Fi (5G 측정을 위해 Wi-Fi를 꺼주세요)",
                "Wi-Fi에 연결되어 있습니다. 5G 속도를 측정하려면 Wi-Fi를 끄고 모바일 데이터를 켜 주세요.",
                false, false, false
            )
        }

        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
            return Snapshot("LAN", "유선(Ethernet) 연결", "이더넷 연결 상태입니다.", false, false, false)
        }

        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
            return Snapshot("기타", "기타 네트워크", "모바일 네트워크가 아닙니다.", false, false, false)
        }

        // ---- Cellular network
        val hasPhonePermission = ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasPhonePermission || tm == null) {
            return Snapshot(
                "모바일", "모바일 네트워크",
                "$carrier · 전화 상태 권한을 허용하면 5G SA(단독모드) / 5G NSA(범용모드) / LTE를 자동 판별합니다.",
                false, false, true
            )
        }

        val dataType = try {
            tm.dataNetworkType
        } catch (t: Throwable) {
            TelephonyManager.NETWORK_TYPE_UNKNOWN
        }

        val display = lastDisplayInfo
        val overrideType = display?.overrideNetworkType
            ?: TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NONE
        val displayNetworkType = display?.networkType ?: TelephonyManager.NETWORK_TYPE_UNKNOWN
        val nrConnected = nrConnectedInServiceState(tm)
        val radioIsNr = displayNetworkType == TelephonyManager.NETWORK_TYPE_NR ||
            dataType == TelephonyManager.NETWORK_TYPE_NR

        return when {
            // 5G SA (단독모드): NR Advanced = SA carrier aggregation (5G+)
            overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED -> Snapshot(
                "5G SA 단독모드", "5G SA (단독모드)",
                "$carrier · NR Advanced · 5G SA 고속 모드(주파수 묶음) 감지 · LTE 앵커 없이 NR 단독 접속",
                true, true, true
            )
            // 5G NSA (범용모드 · LTE 겸용): NR on an LTE anchor
            overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA ||
                overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA_MMWAVE -> {
                val mmwave = overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA_MMWAVE
                Snapshot(
                    "5G NSA 범용모드", "5G NSA (범용모드 · LTE 겸용)",
                    "$carrier · LTE 앵커 + 5G NR(NSA)" + (if (mmwave) " · mmWave" else "") +
                        " · LTE를 함께 쓰는 비독립(NSA) 모드",
                    true, false, true
                )
            }
            // 5G SA (단독모드): NR is the data radio (dataNetworkType == NR)
            radioIsNr -> Snapshot(
                "5G SA 단독모드", "5G SA (단독모드)",
                "$carrier · 5G NR 데이터망 · Standalone(SA) 모드 · LTE 앵커 없음",
                true, true, true
            )
            // Secondary fallback: ServiceState nrState=CONNECTED
            nrConnected -> Snapshot(
                "5G NSA 범용모드", "5G NSA (범용모드 · LTE 겸용)",
                "$carrier · ${typeName(dataType)} 앵커 + NR 연결 감지 · NSA(비독립형) 추정",
                true, false, true
            )
            else -> {
                val caNote = if (overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA) {
                    " · LTE CA(반송파 집성)"
                } else ""
                val name = typeName(dataType)
                Snapshot(
                    name,
                    if (name == "LTE") "LTE" else "$name 연결",
                    "$carrier · $name$caNote · 5G NR 미감지",
                    false, false, true
                )
            }
        }
    }

    private fun nrConnectedInServiceState(tm: TelephonyManager): Boolean {
        val state = try {
            tm.serviceState?.toString().orEmpty()
        } catch (t: Throwable) {
            ""
        }
        return state.contains("nrState=CONNECTED")
    }

    private fun typeName(type: Int): String = when (type) {
        TelephonyManager.NETWORK_TYPE_NR -> "5G NR"
        TelephonyManager.NETWORK_TYPE_LTE -> "LTE"
        TelephonyManager.NETWORK_TYPE_IWLAN -> "IWLAN"
        TelephonyManager.NETWORK_TYPE_UMTS,
        TelephonyManager.NETWORK_TYPE_HSDPA,
        TelephonyManager.NETWORK_TYPE_HSUPA,
        TelephonyManager.NETWORK_TYPE_HSPA,
        TelephonyManager.NETWORK_TYPE_HSPAP -> "3G"
        TelephonyManager.NETWORK_TYPE_EDGE,
        TelephonyManager.NETWORK_TYPE_GPRS -> "2G"
        else -> "MOBILE"
    }
}
