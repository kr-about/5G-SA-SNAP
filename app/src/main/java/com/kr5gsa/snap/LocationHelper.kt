package com.kr5gsa.snap

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Gets the current location with LocationManager and turns it into a Korean street address
 * using Android's Geocoder (Locale.KOREA).
 */
object LocationHelper {

    data class Place(val address: String, val latitude: Double, val longitude: Double)

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    suspend fun currentPlace(context: Context): Place? = withContext(Dispatchers.IO) {
        if (!hasPermission(context)) return@withContext null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return@withContext null
        val location = findLocation(context, lm) ?: return@withContext null
        val address = geocode(context, location.latitude, location.longitude)
            ?: String.format(Locale.US, "%.4f, %.4f", location.latitude, location.longitude)
        Place(address, location.latitude, location.longitude)
    }

    private suspend fun findLocation(context: Context, lm: LocationManager): Location? {
        val last = bestLastKnown(lm)
        if (last != null && System.currentTimeMillis() - last.time < 60_000L) return last

        val providers = ArrayList<String>()
        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) providers.add(LocationManager.GPS_PROVIDER)
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) providers.add(LocationManager.NETWORK_PROVIDER)
        } catch (t: Throwable) {
            // ignore
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            for (provider in providers) {
                val fresh = withTimeoutOrNull(7000L) {
                    suspendCancellableCoroutine<Location?> { cont ->
                        try {
                            lm.getCurrentLocation(
                                provider,
                                null,
                                ContextCompat.getMainExecutor(context)
                            ) { loc ->
                                if (cont.isActive) cont.resume(loc)
                            }
                        } catch (t: Throwable) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                }
                if (fresh != null) return fresh
            }
        }
        return last
    }

    private fun bestLastKnown(lm: LocationManager): Location? {
        var best: Location? = null
        for (provider in listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )) {
            val loc = try {
                lm.getLastKnownLocation(provider)
            } catch (t: Throwable) {
                null
            } ?: continue
            if (best == null || loc.time > best.time) best = loc
        }
        return best
    }

    private suspend fun geocode(context: Context, lat: Double, lng: Double): String? {
        return try {
            val geocoder = Geocoder(context, Locale.KOREA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                withTimeoutOrNull(6000L) {
                    suspendCancellableCoroutine<String?> { cont ->
                        try {
                            geocoder.getFromLocation(lat, lng, 1, object : Geocoder.GeocodeListener {
                                override fun onGeocode(addresses: MutableList<Address>) {
                                    if (cont.isActive) cont.resume(addresses.firstOrNull()?.let { format(it) })
                                }

                                override fun onError(errorMessage: String?) {
                                    if (cont.isActive) cont.resume(null)
                                }
                            })
                        } catch (t: Throwable) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                val list = geocoder.getFromLocation(lat, lng, 1)
                list?.firstOrNull()?.let { format(it) }
            }
        } catch (t: Throwable) {
            null
        }
    }

    private fun format(address: Address): String {
        val city = address.locality ?: address.adminArea ?: ""
        val district = address.subLocality ?: ""
        val street = listOfNotNull(
            address.thoroughfare?.takeIf { it.isNotBlank() },
            address.subThoroughfare?.takeIf { it.isNotBlank() }
        ).joinToString(" ")
        val parts = listOf(city, district, street).filter { it.isNotBlank() }
        val built = if (parts.isNotEmpty()) parts.joinToString(" ") else (address.getAddressLine(0) ?: "")
        return built.take(60)
    }
}
