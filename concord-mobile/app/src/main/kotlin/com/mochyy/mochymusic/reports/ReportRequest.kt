package com.mochyy.mochymusic.reports

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.sqrt

/** One global door into the report sheet: a shake, or the settings row. */
object ReportRequest {
    private val _requests = MutableStateFlow(0L)
    val requests = _requests.asStateFlow()
    fun request() {
        _requests.value++
    }
}

/**
 * Opens the report sheet when the phone is shaken three times, while the account setting is on and
 * the app is in front. One shake is a burst of two strong peaks; three of those have to land within
 * four seconds, so a knock, a pocket or a bumpy ride does nothing. After it opens, the next three
 * seconds are ignored.
 */
@Composable
fun ShakeToReport(enabled: Boolean) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(enabled) {
        if (!enabled) return@DisposableEffect onDispose {}
        val manager = context.getSystemService(SensorManager::class.java)
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var lastShakeAt = 0L
        var lastPeakAt = 0L
        var peaks = 0
        var shakes = 0
        var firstShakeAt = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val force = sqrt(
                    event.values[0] * event.values[0] +
                        event.values[1] * event.values[1] +
                        event.values[2] * event.values[2],
                ) / SensorManager.GRAVITY_EARTH
                val now = SystemClock.elapsedRealtime()
                if (now - lastShakeAt < 3_000L) return
                // walking, a pocket or a car mount stay under ~2.5 g; one sharp knock is not a
                // shake either, so two strong peaks have to land within half a second
                if (force > 3.1f) {
                    peaks = if (now - lastPeakAt <= 500L) peaks + 1 else 1
                    lastPeakAt = now
                    if (peaks >= 2) {
                        peaks = 0
                        // Concord: three separate shakes, not three jolts of one
                        if (now - firstShakeAt > ShakeRunMs) {
                            firstShakeAt = now
                            shakes = 1
                        } else {
                            shakes += 1
                        }
                        if (shakes >= ShakesNeeded) {
                            shakes = 0
                            lastShakeAt = now
                            ReportRequest.request()
                        }
                    }
                } else if (now - lastPeakAt > 500L) {
                    peaks = 0
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        val observer = LifecycleEventObserver { _, event ->
            if (sensor == null || manager == null) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_START -> manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
                Lifecycle.Event.ON_STOP -> manager.unregisterListener(listener)
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            manager?.unregisterListener(listener)
        }
    }
}

/** Shakes in a row before the report sheet opens. */
private const val ShakesNeeded = 3

/** How long "in a row" lasts: three shakes inside this window, or the count starts again. */
private const val ShakeRunMs = 4_000L
