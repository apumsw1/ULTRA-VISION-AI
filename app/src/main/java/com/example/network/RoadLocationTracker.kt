package com.example.network

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.model.GpsReading
import com.example.model.GpsTrackingStatus
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume

class RoadLocationTracker(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val fusedClient: FusedLocationProviderClient by lazy {
        LocationServices.getFusedLocationProviderClient(context)
    }

    private val _gpsStatus = MutableStateFlow(GpsTrackingStatus.GPS_INACTIVE)
    val gpsStatus: StateFlow<GpsTrackingStatus> = _gpsStatus.asStateFlow()

    private val _latestReading = MutableStateFlow<GpsReading?>(null)
    val latestReading: StateFlow<GpsReading?> = _latestReading.asStateFlow()

    private var activeCallback: LocationCallback? = null
    private var lastGeocodedLat: Double = 0.0
    private var lastGeocodedLon: Double = 0.0
    private var lastRoadName: String = ""
    private var lastCityRegion: String = ""
    private var lastCountry: String = ""
    private var lastCountryCode: String = ""

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun isLocationServiceEnabled(): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return runCatching {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    fun startForegroundTracking(onNewReading: (GpsReading) -> Unit) {
        if (!hasLocationPermission()) {
            _gpsStatus.value = GpsTrackingStatus.GPS_PERMISSION_REQUIRED
            return
        }
        if (!isLocationServiceEnabled()) {
            _gpsStatus.value = GpsTrackingStatus.GPS_UNAVAILABLE
            return
        }
        if (activeCallback != null) return

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3000L)
            .setMinUpdateIntervalMillis(1500L)
            .setMinUpdateDistanceMeters(2f)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                scope.launch {
                    val reading = toGpsReading(loc)
                    _latestReading.value = reading
                    _gpsStatus.value = if (loc.accuracy > 45f) {
                        GpsTrackingStatus.GPS_SIGNAL_WEAK
                    } else {
                        GpsTrackingStatus.GPS_ACTIVE
                    }
                    onNewReading(reading)
                }
            }
        }
        activeCallback = callback
        _gpsStatus.value = GpsTrackingStatus.GPS_SIGNAL_WEAK

        runCatching {
            fusedClient.lastLocation.addOnSuccessListener { lastLoc ->
                if (lastLoc != null && _latestReading.value == null) {
                    scope.launch {
                        val reading = toGpsReading(lastLoc)
                        _latestReading.value = reading
                        _gpsStatus.value = if (lastLoc.accuracy > 45f) {
                            GpsTrackingStatus.GPS_SIGNAL_WEAK
                        } else {
                            GpsTrackingStatus.GPS_ACTIVE
                        }
                        onNewReading(reading)
                    }
                }
            }
            fusedClient.requestLocationUpdates(request, callback, Looper.getMainLooper())
        }.onFailure {
            _gpsStatus.value = GpsTrackingStatus.GPS_UNAVAILABLE
            activeCallback = null
        }
    }

    fun stopTracking() {
        activeCallback?.let { cb ->
            runCatching { fusedClient.removeLocationUpdates(cb) }
        }
        activeCallback = null
        _gpsStatus.value = if (!hasLocationPermission()) {
            GpsTrackingStatus.GPS_PERMISSION_REQUIRED
        } else {
            GpsTrackingStatus.GPS_INACTIVE
        }
    }

    private suspend fun toGpsReading(loc: Location): GpsReading {
        val distMovedApprox = kotlin.math.abs(loc.latitude - lastGeocodedLat) +
            kotlin.math.abs(loc.longitude - lastGeocodedLon)
        if (lastRoadName.isBlank() || distMovedApprox > 0.0012) {
            reverseGeocode(loc.latitude, loc.longitude)?.let { addr ->
                lastGeocodedLat = loc.latitude
                lastGeocodedLon = loc.longitude
                lastRoadName = listOfNotNull(addr.thoroughfare, addr.subLocality)
                    .filter { it.isNotBlank() }
                    .joinToString(", ")
                    .ifBlank { addr.featureName.orEmpty() }
                lastCityRegion = listOfNotNull(addr.locality, addr.adminArea)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(", ")
                lastCountry = addr.countryName.orEmpty()
                lastCountryCode = addr.countryCode.orEmpty()
            }
        }
        return GpsReading(
            latitude = loc.latitude,
            longitude = loc.longitude,
            accuracyMeters = if (loc.hasAccuracy()) loc.accuracy else 99f,
            timestampMillis = if (loc.time > 0L) loc.time else System.currentTimeMillis(),
            provider = loc.provider ?: "fused",
            roadName = lastRoadName,
            cityRegion = lastCityRegion,
            country = lastCountry,
            countryCode = lastCountryCode
        )
    }

    @Suppress("DEPRECATION")
    private suspend fun reverseGeocode(lat: Double, lon: Double): Address? = withContext(Dispatchers.IO) {
        if (!Geocoder.isPresent()) return@withContext null
        runCatching {
            val geocoder = Geocoder(context, Locale.getDefault())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine<Address?> { cont ->
                    geocoder.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            if (cont.isActive) cont.resume(addresses.firstOrNull())
                        }

                        override fun onError(errorMessage: String?) {
                            if (cont.isActive) cont.resume(null)
                        }
                    })
                }
            } else {
                geocoder.getFromLocation(lat, lon, 1)?.firstOrNull()
            }
        }.getOrNull()
    }
}
