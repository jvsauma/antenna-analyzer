package com.example.rfantennaanalyzer.data

import android.content.Context
import java.io.File
import java.util.Locale

object CsvExporter {
    fun createCsv(context: Context, records: List<MeasurementRecord>): File {
        val output = File(context.cacheDir, "rf-antenna-readings-${System.currentTimeMillis()}.csv")
        val peak = records.maxOfOrNull { it.rssiDbm } ?: -100
        output.bufferedWriter(Charsets.UTF_8).use { writer ->
            writer.appendLine(
                "timestamp_ms,azimute_theta,elevacao_phi,ssid,bssid,frequencia_mhz,rssi_dbm,ganho_normalizado"
            )
            records.forEach { row ->
                val normalized = Math.pow(10.0, (row.rssiDbm - peak) / 10.0)
                    .coerceIn(0.0, 1.0)
                writer.append(
                    listOf(
                        row.timestampMs.toString(),
                        row.thetaDeg.toString(),
                        row.phiDeg.toString(),
                        csv(row.ssid),
                        csv(row.bssid),
                        row.frequencyMhz.toString(),
                        row.rssiDbm.toString(),
                        String.format(Locale.US, "%.6f", normalized)
                    ).joinToString(",")
                )
                writer.newLine()
            }
        }
        return output
    }

    private fun csv(value: String): String = "\"${value.replace("\"", "\"\"")}\""
}
