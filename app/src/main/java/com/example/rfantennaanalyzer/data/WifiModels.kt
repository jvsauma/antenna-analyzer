package com.example.rfantennaanalyzer.data

data class WifiReading(
    val timestampMs: Long,
    val ssid: String,
    val bssid: String,
    val frequencyMhz: Int,
    val rssiDbm: Int
) {
    val qualityPercent: Int
        get() = (((rssiDbm + 100) / 70f) * 100f).toInt().coerceIn(0, 100)

    val bandLabel: String
        get() = when {
            frequencyMhz in 2400..2500 -> "2.4 GHz"
            frequencyMhz in 4900..5900 -> "5 GHz"
            frequencyMhz in 5925..7125 -> "6 GHz"
            else -> "—"
        }

    val channel: Int
        get() = when {
            frequencyMhz == 2484 -> 14
            frequencyMhz in 2412..2472 -> (frequencyMhz - 2407) / 5
            frequencyMhz in 5000..5895 -> (frequencyMhz - 5000) / 5
            frequencyMhz in 5955..7115 -> (frequencyMhz - 5950) / 5
            else -> -1
        }
}

data class AccessPoint(
    val ssid: String,
    val bssid: String,
    val frequencyMhz: Int,
    val levelDbm: Int,
    val capabilities: String
) {
    val bandLabel: String
        get() = when {
            frequencyMhz in 2400..2500 -> "2.4 GHz"
            frequencyMhz in 4900..5900 -> "5 GHz"
            frequencyMhz in 5925..7125 -> "6 GHz"
            else -> "RF"
        }

    val channel: Int
        get() = when {
            frequencyMhz == 2484 -> 14
            frequencyMhz in 2412..2472 -> (frequencyMhz - 2407) / 5
            frequencyMhz in 5000..5895 -> (frequencyMhz - 5000) / 5
            frequencyMhz in 5955..7115 -> (frequencyMhz - 5950) / 5
            else -> -1
        }
}

data class MeasurementRecord(
    val timestampMs: Long,
    val thetaDeg: Int,
    val phiDeg: Int,
    val ssid: String,
    val bssid: String,
    val frequencyMhz: Int,
    val rssiDbm: Int,
    val gainNormalized: Double = 0.0
)

data class PatternGrid(
    val thetaValues: IntArray,
    val phiValues: IntArray,
    /** Rows are phi, columns are theta. Values are relative received power (0..1). */
    val intensity: Array<FloatArray>
)

data class PatternMetrics(
    val thetaMax: Double?,
    val phiMax: Double?,
    val peakRssi: Double?,
    val hpbwE: Double?,
    val hpbwH: Double?,
    val frontToBackDb: Double?,
    val directivityDbi: Double?
)
