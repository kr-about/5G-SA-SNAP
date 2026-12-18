package com.kr5gsa.snap

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

/**
 * Reads the active network with ConnectivityManager + TelephonyManager and classifies it as
 * 5G SA (NR data network) / 5G NSA (NR present on an LTE anchor) / LTE / Wi-Fi / other.
 */
object NetworkMonitor {

    data class Snapshot(
        val badge: String,      // short text for the HUD badge: "5G SA" / "5G NSA" / "LTE" / "Wi-Fi"
        val title: String,      // card headline
        val detail: String,     // card detail line
        val is5g: Boolean,
        val isSa: Boolean,
        val isCellular: Boolean
    )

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
                "5G SA", "네트워크 없음",
                "활성 네트워크를 찾지 못했습니다. Wi-Fi 또는 모바일 데이터를 확인해 주세요.",
                false, false, false
            )
        }

        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            return Snapshot(
                "Wi-Fi", "Wi-Fi 연결",
                "Wi-Fi에 연결되어 있습니다. 5G SA를 측정하려면 Wi-Fi를 끄고 모바일 데이터를 켜 주세요.",
                false, false, false
            )
        }

        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
            return Snapshot("LAN", "유선(Ethernet) 연결", "이더넷 연결 상태입니다.", false, false, false)
        }

        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
            return Snapshot("5G SA", "기타 네트워크", "모바일 네트워크가 아닙니다.", false, false, false)
        }

        // ---- Cellular network
        val hasPhonePermission = ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasPhonePermission || tm == null) {
            return Snapshot(
                "5G", "모바일 네트워크",
                "$carrier · 전화 상태 권한을 허용하면 5G SA / 5G NSA / LTE를 자동 판별합니다.",
                false, false, true
            )
        }

        val dataType = try {
            tm.dataNetworkType
        } catch (t: Throwable) {
            TelephonyManager.NETWORK_TYPE_UNKNOWN
        }

        val isNrData = dataType == TelephonyManager.NETWORK_TYPE_NR
        val nrConnected = nrConnectedInServiceState(tm)

        return when {
            isNrData -> Snapshot(
                "5G SA", "5G SA (NR) 접속",
                "$carrier · 5G NR 데이터망 · Standalone(SA) 모드 추정",
                true, true, true
            )
            nrConnected -> Snapshot(
                "5G NSA", "5G NSA (NR + LTE)",
                "$carrier · ${typeName(dataType)} 앵커 + NR 연결 감지 · NSA(비독립형) 추정",
                true, false, true
            )
            else -> Snapshot(
                typeName(dataType),
                "${typeName(dataType)} 연결",
                "$carrier · ${typeName(dataType)} · 5G NR 미감지",
                false, false, true
            )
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
