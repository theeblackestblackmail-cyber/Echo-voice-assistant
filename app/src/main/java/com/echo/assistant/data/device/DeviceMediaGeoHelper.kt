package com.echo.assistant.data.device

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.net.Uri
import android.os.Build
import android.provider.CalendarContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.echo.assistant.receiver.GeofenceBroadcastReceiver
import com.echo.assistant.receiver.ReminderAlarmReceiver
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class CalendarEventSummary(
    val id: Long,
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val location: String?
)

data class LocationResult(
    val latitude: Double,
    val longitude: Double,
    val readableAddress: String
)

@Singleton
class DeviceMediaGeoHelper @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val fusedLocationClient by lazy {
        LocationServices.getFusedLocationProviderClient(context)
    }

    fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun readCalendarEvents(startMillis: Long, endMillis: Long): List<CalendarEventSummary> {
        if (!hasPermission(Manifest.permission.READ_CALENDAR)) return emptyList()
        val list = mutableListOf<CalendarEventSummary>()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .appendPath(startMillis.toString())
            .appendPath(endMillis.toString())
            .build()
        val cursor = context.contentResolver.query(
            uri,
            arrayOf(
                CalendarContract.Instances.EVENT_ID,
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.EVENT_LOCATION
            ),
            null,
            null,
            "${CalendarContract.Instances.BEGIN} ASC"
        )
        cursor?.use {
            while (it.moveToNext()) {
                list.add(
                    CalendarEventSummary(
                        id = it.getLong(0),
                        title = it.getString(1) ?: "Untitled event",
                        startMillis = it.getLong(2),
                        endMillis = it.getLong(3),
                        location = it.getString(4)
                    )
                )
            }
        }
        return list
    }

    fun openInsertCalendarEvent(title: String, startMillis: Long, endMillis: Long): Boolean {
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMillis)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMillis)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openCalendarAt(millis: Long): Boolean {
        val uri = CalendarContract.CONTENT_URI.buildUpon()
            .appendPath("time")
            .appendPath(millis.toString())
            .build()
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun scheduleTimedReminder(reminderId: Long, title: String, triggerAtMillis: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            putExtra("reminder_id", reminderId)
            putExtra("reminder_title", title)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            reminderId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
        } else {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun registerGeofenceReminder(
        reminderId: Long,
        title: String,
        lat: Double,
        lon: Double,
        radiusMeters: Float = 200f
    ): Result<Boolean> = runCatching {
        if (!hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) {
            error("Fine location permission is required for location reminders.")
        }
        val geofencingClient = LocationServices.getGeofencingClient(context)
        val geofence = Geofence.Builder()
            .setRequestId("echo_rem_$reminderId")
            .setCircularRegion(lat, lon, radiusMeters)
            .setExpirationDuration(Geofence.NEVER_EXPIRE)
            .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER)
            .build()
        val request = GeofencingRequest.Builder()
            .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
            .addGeofence(geofence)
            .build()
        val intent = Intent(context, GeofenceBroadcastReceiver::class.java).apply {
            putExtra("reminder_title", title)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            (reminderId + 50000).toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        geofencingClient.addGeofences(request, pi).await()
        true
    }

    @SuppressLint("MissingPermission")
    suspend fun getCurrentLocation(): LocationResult? {
        if (!hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) &&
            !hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
        ) {
            return null
        }
        val location = runCatching { fusedLocationClient.lastLocation.await() }.getOrNull() ?: return null
        val readable = runCatching {
            val geocoder = Geocoder(context, Locale.getDefault())
            @Suppress("DEPRECATION")
            val addresses = geocoder.getFromLocation(location.latitude, location.longitude, 1)
            val addr = addresses?.firstOrNull()
            listOfNotNull(addr?.thoroughfare, addr?.locality, addr?.adminArea).joinToString(", ")
                .ifBlank { "${"%.4f".format(location.latitude)}, ${"%.4f".format(location.longitude)}" }
        }.getOrDefault("${"%.4f".format(location.latitude)}, ${"%.4f".format(location.longitude)}")
        return LocationResult(location.latitude, location.longitude, readable)
    }

    suspend fun geocodeAddress(address: String): Pair<Double, Double>? {
        return runCatching {
            val geocoder = Geocoder(context, Locale.getDefault())
            @Suppress("DEPRECATION")
            val results = geocoder.getFromLocationName(address, 1)
            val first = results?.firstOrNull() ?: return null
            first.latitude to first.longitude
        }.getOrNull()
    }

    fun queryPhotos(
        startEpochSec: Long? = null,
        endEpochSec: Long? = null,
        keyword: String? = null,
        limit: Int = 12
    ): List<String> {
        val hasPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasPermission(Manifest.permission.READ_MEDIA_IMAGES)
        } else {
            hasPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        if (!hasPerm) return emptyList()

        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (startEpochSec != null && endEpochSec != null) {
            clauses.add("${MediaStore.Images.Media.DATE_TAKEN} BETWEEN ? AND ?")
            args.add((startEpochSec * 1000).toString())
            args.add((endEpochSec * 1000).toString())
        }
        if (!keyword.isNullOrBlank()) {
            clauses.add("(${MediaStore.Images.Media.DISPLAY_NAME} LIKE ? OR ${MediaStore.Images.Media.BUCKET_DISPLAY_NAME} LIKE ?)")
            args.add("%$keyword%")
            args.add("%$keyword%")
        }
        val selection = if (clauses.isEmpty()) null else clauses.joinToString(" AND ")
        val uris = mutableListOf<String>()
        val cursor = context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Images.Media._ID),
            selection,
            if (args.isEmpty()) null else args.toTypedArray(),
            "${MediaStore.Images.Media.DATE_TAKEN} DESC"
        )
        cursor?.use {
            val idIdx = it.getColumnIndex(MediaStore.Images.Media._ID)
            while (it.moveToNext() && uris.size < limit) {
                val id = it.getLong(idIdx)
                val contentUri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                uris.add(contentUri.toString())
            }
        }
        return uris
    }

    fun findFilesByName(query: String, limit: Int = 6): List<Pair<String, String>> {
        val results = mutableListOf<Pair<String, String>>()
        val uri = MediaStore.Files.getContentUri("external")
        val cursor = runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME),
                "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?",
                arrayOf("%$query%"),
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
            )
        }.getOrNull()
        cursor?.use {
            while (it.moveToNext() && results.size < limit) {
                val id = it.getLong(0)
                val name = it.getString(1) ?: "Unnamed file"
                val fileUri = ContentUris.withAppendedId(uri, id).toString()
                results.add(name to fileUri)
            }
        }
        return results
    }

    fun openCamera(video: Boolean = false, frontFacing: Boolean = false): Boolean {
        val action = if (video) android.provider.MediaStore.ACTION_VIDEO_CAPTURE
        else android.provider.MediaStore.ACTION_IMAGE_CAPTURE
        val intent = Intent(action).apply {
            if (frontFacing) {
                putExtra("android.intent.extras.CAMERA_FACING", 1)
                putExtra("android.intent.extras.LENS_FACING_FRONT", 1)
                putExtra("android.intent.extra.USE_FRONT_CAMERA", true)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openDownloads(): Boolean {
        val intent = Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun formatTimeRange(startMillis: Long): String {
        val fmt = SimpleDateFormat("EEE, MMM d 'at' h:mm a", Locale.getDefault())
        return fmt.format(Date(startMillis))
    }

    fun dayRange(daysOffset: Int): Pair<Long, Long> {
        val cal = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, daysOffset)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
        }
        val start = cal.timeInMillis
        cal.add(Calendar.DAY_OF_YEAR, 1)
        return start to cal.timeInMillis
    }
}
