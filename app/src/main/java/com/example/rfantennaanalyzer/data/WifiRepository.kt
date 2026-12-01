package com.example.rfantennaanalyzer.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat

class WifiRepository(context: Context) {
    private val appContext = context.applicationContext
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    @Volatile
    private var callbackWifiInfo: WifiInfo? = null

    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    fun hasScanPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun registerNetworkCallback() {
        if (networkCallback != null) return

        fun updateFromCapabilities(capabilities: NetworkCapabilities) {
            if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                callbackWifiInfo = capabilities.transportInfo as? WifiInfo
            } else {
                callbackWifiInfo = null
            }
        }

        val callback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            object : ConnectivityManager.NetworkCallback(
                ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO
            ) {
                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities
                ) {
                    updateFromCapabilities(networkCapabilities)
                }

                override fun onLost(network: Network) {
                    callbackWifiInfo = null
                }
            }
        } else {
            object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities
                ) {
                    updateFromCapabilities(networkCapabilities)
                }

                override fun onLost(network: Network) {
                    callbackWifiInfo = null
                }
            }
        }

        networkCallback = callback
        try {
            connectivityManager.registerDefaultNetworkCallback(callback)
            val active = connectivityManager.activeNetwork
            val caps = active?.let { connectivityManager.getNetworkCapabilities(it) }
            if (caps != null) updateFromCapabilities(caps)
        } catch (_: SecurityException) {
            networkCallback = null
        } catch (_: RuntimeException) {
            networkCallback = null
        }
    }

    fun unregisterNetworkCallback() {
        val callback = networkCallback ?: return
        try {
            connectivityManager.unregisterNetworkCallback(callback)
        } catch (_: RuntimeException) {
            // The callback may already have been removed by the platform.
        }
        networkCallback = null
        callbackWifiInfo = null
    }

    @Suppress("DEPRECATION")
    fun readConnectedNetwork(): WifiReading? {
        val info = try {
            wifiManager.connectionInfo
        } catch (_: SecurityException) {
            null
        } ?: callbackWifiInfo ?: return null

        if (info.networkId == -1 || info.rssi <= -127 || info.frequency <= 0) return null

        val rawSsid = info.ssid.orEmpty()
        val ssid = if (rawSsid == WifiManager.UNKNOWN_SSID) "SSID oculto" else rawSsid.trim('"')
        return WifiReading(
            timestampMs = System.currentTimeMillis(),
            ssid = ssid,
            bssid = info.bssid.orEmpty().ifBlank { "Indisponível" },
            frequencyMhz = info.frequency,
            rssiDbm = info.rssi
        )
    }

    fun requestScan(): Boolean {
        return try {
            wifiManager.startScan()
        } catch (_: SecurityException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    fun getScanResults(): List<AccessPoint> {
        return try {
            wifiManager.scanResults
                .map {
                    AccessPoint(
                        ssid = it.SSID.orEmpty().ifBlank { "SSID oculto" },
                        bssid = it.BSSID.orEmpty(),
                        frequencyMhz = it.frequency,
                        levelDbm = it.level,
                        capabilities = it.capabilities.orEmpty()
                    )
                }
                .distinctBy { it.bssid }
                .sortedByDescending { it.levelDbm }
        } catch (_: SecurityException) {
            emptyList()
        } catch (_: RuntimeException) {
            emptyList()
        }
    }
}
