package com.example.rfantennaanalyzer.domain

import com.example.rfantennaanalyzer.data.MeasurementRecord
import com.example.rfantennaanalyzer.data.PatternGrid
import com.example.rfantennaanalyzer.data.PatternMetrics
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

class PatternAnalyzer(records: List<MeasurementRecord>) {
    private val points: List<MeasurementRecord> = records
    private val aggregated: Map<Pair<Int, Int>, Double> = records
        .groupBy { normalizeTheta(it.thetaDeg) to it.phiDeg.coerceIn(0, 180) }
        .mapValues { (_, values) -> values.map { it.rssiDbm.toDouble() }.average() }

    private val peakRssi: Double? = aggregated.values.maxOrNull()

    fun extrapolateByRevolution(): PatternGrid {
        val thetaValues = (0..350 step 10).toList().toIntArray()
        val phiValues = (0..180 step 10).toList().toIntArray()
        val peak = peakRssi ?: -100.0

        val hCut = aggregated.entries
            .filter { abs(it.key.second - 90) <= 12 }
            .map { it.key.first.toDouble() to relativePower(it.value, peak) }
        val eCut = aggregated.entries
            .filter { circularDistance(it.key.first, 0) <= 12 }
            .map { it.key.second.toDouble() to relativePower(it.value, peak) }

        val revolvedCut = if (hCut.isNotEmpty() && eCut.isEmpty()) {
            hCut.map { (theta, power) -> min(theta, 360.0 - theta) to power }
                .groupBy { it.first.toInt() }
                .map { (angle, values) -> angle.toDouble() to values.map { it.second }.average() }
        } else {
            emptyList()
        }

        val result = Array(phiValues.size) { FloatArray(thetaValues.size) }
        for (pIndex in phiValues.indices) {
            val phi = phiValues[pIndex].toDouble()
            for (tIndex in thetaValues.indices) {
                val theta = thetaValues[tIndex].toDouble()
                val value = when {
                    hCut.isNotEmpty() && eCut.isNotEmpty() -> {
                        (interpolateCircular(hCut, theta) * interpolateLinear(eCut, phi)).coerceIn(0.0, 1.0)
                    }
                    eCut.isNotEmpty() -> interpolateLinear(eCut, phi)
                    revolvedCut.isNotEmpty() -> interpolateLinear(revolvedCut, phi)
                    hCut.isNotEmpty() -> {
                        val polarAngle = acos(cos(theta * PI / 180.0)).let { it * 180.0 / PI }
                        interpolateCircular(hCut, polarAngle)
                    }
                    else -> nearestPower(theta, phi, peak)
                }
                result[pIndex][tIndex] = value.toFloat().coerceIn(0f, 1f)
            }
        }
        return PatternGrid(thetaValues, phiValues, result)
    }

    fun metrics(grid: PatternGrid? = null): PatternMetrics {
        val peakEntry = aggregated.maxByOrNull { it.value }
        val peak = peakEntry?.value
        val thetaMax = peakEntry?.key?.first?.toDouble()
        val phiMax = peakEntry?.key?.second?.toDouble()

        val hCut = aggregated.entries
            .filter { abs(it.key.second - 90) <= 12 }
            .map { it.key.first.toDouble() to it.value }
        val eCut = aggregated.entries
            .filter { circularDistance(it.key.first, 0) <= 12 }
            .map { it.key.second.toDouble() to it.value }

        val hpbwH = hpbw(hCut, circular = true)
        val hpbwE = hpbw(eCut, circular = false)
        val frontBack = if (peakEntry != null) {
            val oppositeTheta = normalizeTheta(peakEntry.key.first + 180)
            val oppositePhi = 180 - peakEntry.key.second
            val back = aggregated.minByOrNull { (key, _) ->
                angularDistanceSquared(key.first, key.second, oppositeTheta.toDouble(), oppositePhi.toDouble())
            }
            back?.value?.let { peakEntry.value - it }
        } else null

        val directivity = grid?.let { estimateDirectivityDbI(it) }

        return PatternMetrics(
            thetaMax = thetaMax,
            phiMax = phiMax,
            peakRssi = peak,
            hpbwE = hpbwE,
            hpbwH = hpbwH,
            frontToBackDb = frontBack,
            directivityDbi = directivity
        )
    }

    private fun hpbw(samples: List<Pair<Double, Double>>, circular: Boolean): Double? {
        if (samples.size < 3) return null
        val merged = samples.groupBy { it.first }.map { (angle, values) ->
            angle to values.map { it.second }.average()
        }.sortedBy { it.first }
        val peak = merged.maxByOrNull { it.second } ?: return null
        val peakAngle = peak.first
        val threshold = peak.second - 3.0
        val relative = merged.map { (angle, value) ->
            val delta = if (circular) signedAngleDifference(angle, peakAngle) else angle - peakAngle
            delta to value
        }.sortedBy { it.first }
        val left = crossing(relative.filter { it.first <= 0.0 }.sortedBy { it.first }, threshold, fromRight = true)
        val right = crossing(relative.filter { it.first >= 0.0 }.sortedBy { it.first }, threshold, fromRight = false)
        if (left == null || right == null || right <= left) return null
        return right - left
    }

    private fun crossing(
        values: List<Pair<Double, Double>>,
        threshold: Double,
        fromRight: Boolean
    ): Double? {
        if (values.size < 2) return null
        val ordered = if (fromRight) values.asReversed() else values
        for (i in 0 until ordered.lastIndex) {
            val inside = ordered[i]
            val outside = ordered[i + 1]
            if (inside.second >= threshold && outside.second <= threshold) {
                val denominator = outside.second - inside.second
                if (abs(denominator) < 1e-9) return outside.first
                val fraction = (threshold - inside.second) / denominator
                return inside.first + fraction * (outside.first - inside.first)
            }
        }
        return null
    }

    private fun estimateDirectivityDbI(grid: PatternGrid): Double? {
        if (grid.intensity.isEmpty() || grid.thetaValues.size < 2 || grid.phiValues.size < 2) return null
        val deltaTheta = 2.0 * PI / grid.thetaValues.size
        val deltaPhi = PI / (grid.phiValues.size - 1)
        var solidAngle = 0.0

        for (p in grid.phiValues.indices) {
            val phiRad = grid.phiValues[p] * PI / 180.0
            val row = grid.intensity[p]
            for (t in row.indices) {
                val power = row[t].toDouble().coerceIn(0.0, 1.0)
                solidAngle += power * sin(phiRad) * deltaPhi * deltaTheta
            }
        }
        if (solidAngle <= 1e-9) return null
        val directivity = 4.0 * PI / solidAngle
        return 10.0 * kotlin.math.log10(max(1.0, directivity))
    }

    private fun nearestPower(theta: Double, phi: Double, peak: Double): Double {
        val candidate = aggregated.minByOrNull { (key, _) ->
            angularDistanceSquared(key.first, key.second, theta, phi)
        } ?: return 0.0
        return relativePower(candidate.value, peak)
    }

    private fun relativePower(valueDbm: Double, peakDbm: Double): Double =
        10.0.pow((valueDbm - peakDbm) / 10.0).coerceIn(0.0, 1.0)

    private fun interpolateLinear(samples: List<Pair<Double, Double>>, angle: Double): Double {
        if (samples.isEmpty()) return 0.0
        val sorted = samples.groupBy { it.first }.map { (a, v) -> a to v.map { it.second }.average() }
            .sortedBy { it.first }
        if (sorted.size == 1) return sorted.first().second
        val x = angle.coerceIn(sorted.first().first, sorted.last().first)
        if (x <= sorted.first().first) return sorted.first().second
        if (x >= sorted.last().first) return sorted.last().second
        for (i in 0 until sorted.lastIndex) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (x in a.first..b.first) {
                val fraction = (x - a.first) / (b.first - a.first)
                return a.second + fraction * (b.second - a.second)
            }
        }
        return sorted.last().second
    }

    private fun interpolateCircular(samples: List<Pair<Double, Double>>, angle: Double): Double {
        if (samples.isEmpty()) return 0.0
        val sorted = samples.groupBy { normalizeTheta(it.first.toInt()).toDouble() }
            .map { (a, v) -> a to v.map { it.second }.average() }
            .sortedBy { it.first }
        if (sorted.size == 1) return sorted.first().second
        val x = ((angle % 360.0) + 360.0) % 360.0
        for (i in 0 until sorted.lastIndex) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (x in a.first..b.first) {
                val f = (x - a.first) / (b.first - a.first)
                return a.second + f * (b.second - a.second)
            }
        }
        val a = sorted.last()
        val b = sorted.first().let { it.first + 360.0 to it.second }
        val adjustedX = if (x < sorted.first().first) x + 360.0 else x
        val f = (adjustedX - a.first) / (b.first - a.first)
        return a.second + f * (b.second - a.second)
    }

    private fun angularDistanceSquared(thetaA: Int, phiA: Int, thetaB: Double, phiB: Double): Double {
        val dTheta = circularDistance(thetaA, thetaB.toInt()).toDouble() * cos(phiA * PI / 180.0)
        val dPhi = phiA - phiB
        return dTheta * dTheta + dPhi * dPhi
    }

    private fun signedAngleDifference(angle: Double, reference: Double): Double {
        return ((angle - reference + 540.0) % 360.0) - 180.0
    }

    private fun circularDistance(a: Int, b: Int): Int {
        val delta = abs(normalizeTheta(a) - normalizeTheta(b))
        return min(delta, 360 - delta)
    }

    private fun normalizeTheta(value: Int): Int = ((value % 360) + 360) % 360
}
