package com.sphone.os

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.Base64
import android.util.Size
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.Collator
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * S Phone tətbiqlərinin (assets/apps.js) telefonla əlaqəsi: kontaktlar, zənglər, qalereya, musiqi,
 * təqvim, saat, fayllar, səsyazma və kompas. Hər icazə yalnız həmin tətbiqdə istifadəçidən soruşulur.
 */
class OwnBridge(private val activity: Activity, private val js: (String, String) -> Unit) : SensorEventListener {

    private val worker = Executors.newFixedThreadPool(3)
    private val durations = ConcurrentHashMap<String, Long>()
    private var recorder: MediaRecorder? = null
    private var recordStarted = 0L
    private var recordFile: File? = null
    private var voice: MediaPlayer? = null
    @Volatile private var voiceName = ""
    private var headingSent = 0L

    private val resolver get() = activity.contentResolver
    private val sensors get() = activity.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    private inline fun <T> safe(fallback: T, block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        fallback
    }

    private fun ui(block: () -> Unit) = activity.runOnUiThread(block)

    private fun toast(message: String) = ui { Toast.makeText(activity, message, Toast.LENGTH_SHORT).show() }

    private fun open(intent: Intent) = ui {
        if (!safe(false) { activity.startActivity(intent); true }) {
            Toast.makeText(activity, "Bu telefonda açıla bilmədi", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------------- İcazələr ----------------

    private fun permissions(group: String): Array<String> = when (group) {
        "contacts" -> arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
        "phone" -> arrayOf(Manifest.permission.CALL_PHONE)
        "calllog" -> arrayOf(Manifest.permission.READ_CALL_LOG)
        "media" -> when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            )
            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        "audio" ->
            if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_AUDIO)
            else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        "files" -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        "mic" -> arrayOf(Manifest.permission.RECORD_AUDIO)
        "calendar" -> arrayOf(Manifest.permission.READ_CALENDAR)
        else -> emptyArray()
    }

    private fun granted(permission: String) = activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    @JavascriptInterface
    fun has(group: String): Boolean {
        if (group == "files" && Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager()
        val list = permissions(group)
        if (list.isEmpty()) return false
        // Android 14+: istifadəçi yalnız seçdiyi şəkillərə icazə verə bilər
        return if (group == "media") list.any { granted(it) } else granted(list[0])
    }

    @JavascriptInterface
    fun ask(group: String) {
        if (group == "files" && Build.VERSION.SDK_INT >= 30) {
            ui {
                val own = Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.fromParts("package", activity.packageName, null)
                )
                if (!safe(false) { activity.startActivity(own); true }) {
                    open(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }
            }
            return
        }
        val list = permissions(group)
        if (list.isNotEmpty()) ui { activity.requestPermissions(list, REQUEST) }
    }

    // ---------------- Kontaktlar və zənglər ----------------

    private fun digits(number: String) = number.filter { it.isDigit() }

    @JavascriptInterface
    fun contacts(): String = safe("[]") {
        val numbers = HashMap<Long, MutableList<String>>()
        val phone = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        resolver.query(
            phone, arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID, ContactsContract.CommonDataKinds.Phone.NUMBER
            ), null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                val number = c.getString(1) ?: continue
                val list = numbers.getOrPut(c.getLong(0)) { mutableListOf() }
                if (list.none { digits(it) == digits(number) }) list.add(number)
            }
        }
        val people = mutableListOf<Pair<String, JSONObject>>()
        resolver.query(
            ContactsContract.Contacts.CONTENT_URI, arrayOf(
                ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
                ContactsContract.Contacts.STARRED
            ), null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val name = c.getString(1)?.takeIf { it.isNotBlank() } ?: continue
                people.add(
                    name to JSONObject().put("id", id.toString()).put("name", name)
                        .put("starred", c.getInt(2) == 1).put("numbers", JSONArray(numbers[id] ?: emptyList<String>()))
                )
            }
        }
        val collator = Collator.getInstance(Locale("az"))
        people.sortWith(Comparator { a, b -> collator.compare(a.first, b.first) })
        JSONArray(people.map { it.second }).toString()
    }

    @JavascriptInterface
    fun saveContact(name: String, number: String): Boolean = safe(false) {
        val operations = ArrayList<ContentProviderOperation>()
        operations.add(
            ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null).build()
        )
        operations.add(
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name).build()
        )
        operations.add(
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, number)
                .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
                .build()
        )
        resolver.applyBatch(ContactsContract.AUTHORITY, operations)
        true
    }

    @JavascriptInterface
    fun star(id: String, on: Boolean): Boolean = safe(false) {
        val values = ContentValues().apply { put(ContactsContract.Contacts.STARRED, if (on) 1 else 0) }
        resolver.update(
            ContactsContract.Contacts.CONTENT_URI, values, ContactsContract.Contacts._ID + "=?", arrayOf(id)
        ) > 0
    }

    @JavascriptInterface
    fun editContact(id: String) {
        val contact = id.toLongOrNull() ?: return
        open(
            Intent(Intent.ACTION_EDIT).setDataAndType(
                ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contact),
                ContactsContract.Contacts.CONTENT_ITEM_TYPE
            )
        )
    }

    @JavascriptInterface
    fun call(number: String) {
        val action = if (granted(Manifest.permission.CALL_PHONE)) Intent.ACTION_CALL else Intent.ACTION_DIAL
        open(Intent(action, Uri.fromParts("tel", number, null)))
    }

    @JavascriptInterface
    fun sms(number: String) = open(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)))

    @JavascriptInterface
    fun callLog(): String = safe("[]") {
        val result = JSONArray()
        resolver.query(
            CallLog.Calls.CONTENT_URI, arrayOf(
                CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE, CallLog.Calls.DATE,
                CallLog.Calls.DURATION
            ), null, null, CallLog.Calls.DATE + " DESC"
        )?.use { c ->
            while (result.length() < 100 && c.moveToNext()) {
                result.put(
                    JSONObject().put("number", c.getString(0) ?: "").put("name", c.getString(1) ?: "")
                        .put("type", c.getInt(2)).put("date", c.getLong(3)).put("duration", c.getLong(4))
                )
            }
        }
        result.toString()
    }

    // ---------------- Qalereya ----------------

    private fun mediaUri(key: String): Uri? {
        val id = key.drop(1).toLongOrNull() ?: return null
        val base = if (key.startsWith("v")) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        return ContentUris.withAppendedId(base, id)
    }

    private fun readMedia(video: Boolean, into: MutableList<Pair<Long, JSONObject>>) {
        val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val columns = mutableListOf("_id", "datetaken", "date_added", "_display_name", "_size", "width", "height", "bucket_display_name")
        if (video) columns.add("duration")
        resolver.query(base, columns.toTypedArray(), null, null, "date_added DESC")?.use { c ->
            var count = 0
            while (count < 2000 && c.moveToNext()) {
                count++
                val date = c.getLong(1).takeIf { it > 0 } ?: (c.getLong(2) * 1000)
                into.add(
                    date to JSONObject().put("id", c.getLong(0)).put("video", video).put("date", date)
                        .put("name", c.getString(3) ?: "").put("size", c.getLong(4))
                        .put("width", c.getInt(5)).put("height", c.getInt(6)).put("album", c.getString(7) ?: "")
                        .put("duration", if (video) c.getLong(8) else 0L)
                )
            }
        }
    }

    @JavascriptInterface
    fun media(): String {
        val all = mutableListOf<Pair<Long, JSONObject>>()
        safe(Unit) { readMedia(false, all) }
        safe(Unit) { readMedia(true, all) }
        all.sortByDescending { it.first }
        return JSONArray(all.map { it.second }).toString()
    }

    private fun dataUrl(bitmap: Bitmap, quality: Int): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    @Suppress("DEPRECATION")
    private fun thumbnail(key: String): Bitmap? {
        val uri = mediaUri(key) ?: return null
        if (Build.VERSION.SDK_INT >= 29) return resolver.loadThumbnail(uri, Size(320, 320), null)
        val id = ContentUris.parseId(uri)
        return if (key.startsWith("v")) {
            MediaStore.Video.Thumbnails.getThumbnail(resolver, id, MediaStore.Video.Thumbnails.MINI_KIND, null)
        } else {
            MediaStore.Images.Thumbnails.getThumbnail(resolver, id, MediaStore.Images.Thumbnails.MINI_KIND, null)
        }
    }

    /** Kiçik şəkillər arxa planda hazırlanır və bir-bir interfeysə göndərilir */
    @JavascriptInterface
    fun thumbs(keys: String) {
        keys.split(",").filter { Regex("[iv]\\d+").matches(it) }.forEach { key ->
            worker.execute {
                val data = safe("") { thumbnail(key)?.let { dataUrl(it, 78) } ?: "" }
                js("onThumb", "${JSONObject.quote(key)},${JSONObject.quote(data)}")
            }
        }
    }

    private fun decodePhoto(uri: Uri): Bitmap? {
        val limit = 2048
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val big = maxOf(info.size.width, info.size.height)
                if (big > limit) {
                    decoder.setTargetSize(
                        maxOf(1, info.size.width * limit / big), maxOf(1, info.size.height * limit / big)
                    )
                }
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val options = BitmapFactory.Options()
        options.inSampleSize = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / options.inSampleSize > limit) options.inSampleSize *= 2
        val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
        val turn = resolver.query(uri, arrayOf("orientation"), null, null, null)?.use {
            if (it.moveToFirst()) it.getInt(0) else 0
        } ?: 0
        if (turn == 0) return bitmap
        val matrix = Matrix().apply { postRotate(turn.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    @JavascriptInterface
    fun photo(id: String) {
        val uri = mediaUri("i$id") ?: return
        worker.execute {
            val data = safe("") { decodePhoto(uri)?.let { dataUrl(it, 88) } ?: "" }
            js("onPhoto", "${JSONObject.quote(id)},${JSONObject.quote(data)}")
        }
    }

    @JavascriptInterface
    fun playVideo(id: String) {
        val uri = mediaUri("v$id") ?: return
        MusicPlayer.pause()
        open(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    @JavascriptInterface
    fun share(key: String) {
        val uri = mediaUri(key) ?: return
        val send = Intent(Intent.ACTION_SEND)
            .setType(if (key.startsWith("v")) "video/*" else "image/*")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri("", uri)
        open(Intent.createChooser(send, "Paylaş"))
    }

    @JavascriptInterface
    fun canDelete(): Boolean = Build.VERSION.SDK_INT >= 30

    /** Silməni Android özü ayrıca pəncərədə təsdiq etdirir */
    @JavascriptInterface
    fun remove(key: String) {
        val uri = mediaUri(key) ?: return
        if (Build.VERSION.SDK_INT < 30) return
        ui {
            val done = safe(false) {
                val request = MediaStore.createDeleteRequest(resolver, listOf(uri))
                activity.startIntentSenderForResult(request.intentSender, DELETE, null, 0, 0, 0)
                true
            }
            if (!done) toast("Silmək alınmadı")
        }
    }

    // ---------------- Musiqi ----------------

    private val library = ConcurrentHashMap<Long, MusicPlayer.Track>()

    @JavascriptInterface
    fun tracks(): String = safe("[]") {
        val result = JSONArray()
        resolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            arrayOf("_id", "title", "artist", "duration"), "is_music != 0", null, "title COLLATE NOCASE"
        )?.use { c ->
            while (result.length() < 3000 && c.moveToNext()) {
                val id = c.getLong(0)
                val title = c.getString(1) ?: "Adsız"
                val artist = c.getString(2)?.takeIf { it != "<unknown>" } ?: "Naməlum ifaçı"
                library[id] = MusicPlayer.Track(id, title, artist)
                result.put(
                    JSONObject().put("id", id).put("title", title).put("artist", artist).put("duration", c.getLong(3))
                )
            }
        }
        result.toString()
    }

    @JavascriptInterface
    fun playTracks(ids: String, index: Int) {
        val list = ids.split(",").mapNotNull { it.toLongOrNull() }.mapNotNull { library[it] }
        if (list.isNotEmpty()) MusicPlayer.play(activity.applicationContext, list, index)
    }

    @JavascriptInterface
    fun musicToggle() = MusicPlayer.toggle()

    @JavascriptInterface
    fun musicNext() = MusicPlayer.next()

    @JavascriptInterface
    fun musicPrev() = MusicPlayer.previous()

    @JavascriptInterface
    fun musicSeek(position: Int) = MusicPlayer.seek(position)

    @JavascriptInterface
    fun musicMode(shuffle: Boolean, repeat: Boolean) {
        MusicPlayer.shuffle = shuffle
        MusicPlayer.repeat = repeat
    }

    @JavascriptInterface
    fun musicState(): String = MusicPlayer.state().toString()

    // ---------------- Təqvim ----------------

    @JavascriptInterface
    fun events(from: String, to: String): String = safe("[]") {
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uri, from.toLong())
        ContentUris.appendId(uri, to.toLong())
        val result = JSONArray()
        resolver.query(
            uri.build(), arrayOf(
                CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY
            ), null, null, CalendarContract.Instances.BEGIN + " ASC"
        )?.use { c ->
            while (result.length() < 500 && c.moveToNext()) {
                result.put(
                    JSONObject().put("id", c.getLong(0)).put("title", c.getString(1) ?: "")
                        .put("begin", c.getLong(2)).put("allDay", c.getInt(3) == 1)
                )
            }
        }
        result.toString()
    }

    @JavascriptInterface
    fun addEvent(begin: String) {
        val start = begin.toLongOrNull() ?: return
        open(
            Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
                .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + 3_600_000L)
        )
    }

    @JavascriptInterface
    fun openEvent(id: String) {
        val event = id.toLongOrNull() ?: return
        open(Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, event)))
    }

    // ---------------- Saat ----------------

    @JavascriptInterface
    fun alarm(hour: Int, minute: Int) = open(
        Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
            .putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
            .putExtra(AlarmClock.EXTRA_MESSAGE, "S Phone")
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
    )

    @JavascriptInterface
    fun alarms() = open(Intent(AlarmClock.ACTION_SHOW_ALARMS))

    private fun timerIntent(): PendingIntent = PendingIntent.getBroadcast(
        activity, 40, Intent(activity, TimerReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    @JavascriptInterface
    fun timer(ms: Int) {
        if (ms <= 0) return
        val manager = activity.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val end = System.currentTimeMillis() + ms
        val exact = Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()
        if (exact) manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, timerIntent())
        else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, timerIntent())
        Prefs.store(activity).edit().putLong("timerEnd", end).putLong("timerTotal", ms.toLong()).apply()
    }

    @JavascriptInterface
    fun timerCancel() {
        (activity.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(timerIntent())
        Prefs.store(activity).edit().remove("timerEnd").remove("timerTotal").apply()
    }

    @JavascriptInterface
    fun timerState(): String {
        val store = Prefs.store(activity)
        return JSONObject().put("end", store.getLong("timerEnd", 0)).put("total", store.getLong("timerTotal", 0)).toString()
    }

    // ---------------- Fayllar ----------------

    @Suppress("DEPRECATION")
    private fun root(): File = Environment.getExternalStorageDirectory().canonicalFile

    /** Yalnız telefonun ümumi yaddaşı daxilindəki yollar qəbul edilir */
    private fun resolve(path: String): File? {
        val base = root()
        val file = (if (path.startsWith("/")) File(path) else File(base, path)).canonicalFile
        return if (file == base || file.path.startsWith(base.path + "/")) file else null
    }

    @JavascriptInterface
    fun list(path: String): String = safe("null") {
        val folder = resolve(path)
        val children = folder?.takeIf { it.isDirectory }?.listFiles()
        if (children == null) {
            "null"
        } else {
            val visible = children.filter { !it.name.startsWith(".") }
                .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
            val items = JSONArray()
            visible.take(500).forEach {
                val size = if (it.isDirectory) (it.list()?.size ?: 0).toLong() else it.length()
                items.put(
                    JSONObject().put("name", it.name).put("path", it.path).put("dir", it.isDirectory)
                        .put("size", size).put("date", it.lastModified())
                )
            }
            JSONObject().put("items", items).put("more", maxOf(0, visible.size - 500)).toString()
        }
    }

    @JavascriptInterface
    fun openFile(path: String) {
        val file = safe<File?>(null) { resolve(path)?.takeIf { it.isFile } } ?: return
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
        MediaScannerConnection.scanFile(activity, arrayOf(file.path), arrayOf(mime)) { _, uri ->
            if (uri == null) toast("Bu fayl açıla bilmədi")
            else open(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }
    }

    @JavascriptInterface
    fun deleteFile(path: String): Boolean = safe(false) {
        val file = resolve(path)?.takeIf { it.isFile }
        val done = file?.delete() == true
        if (done) MediaScannerConnection.scanFile(activity, arrayOf(file!!.path), null, null)
        done
    }

    // ---------------- Səsyazma ----------------

    private fun recordFolder() = File(activity.filesDir, "recordings").apply { mkdirs() }

    private fun recording(name: String): File? =
        if (Regex("rec_\\d+\\.m4a").matches(name)) File(recordFolder(), name).takeIf { it.isFile } else null

    @JavascriptInterface
    @Synchronized
    fun recordStart(): Boolean {
        if (recorder != null) return true
        recordStopPlay()
        MusicPlayer.pause()
        val file = File(recordFolder(), "rec_${System.currentTimeMillis()}.m4a")
        @Suppress("DEPRECATION")
        val next = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(activity) else MediaRecorder()
        return try {
            next.setAudioSource(MediaRecorder.AudioSource.MIC)
            next.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            next.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            next.setAudioEncodingBitRate(128_000)
            next.setAudioSamplingRate(44_100)
            next.setOutputFile(file.path)
            next.prepare()
            next.start()
            recorder = next
            recordFile = file
            recordStarted = SystemClock.elapsedRealtime()
            true
        } catch (e: Exception) {
            next.release()
            file.delete()
            false
        }
    }

    @JavascriptInterface
    @Synchronized
    fun recordStop() {
        val current = recorder ?: return
        recorder = null
        // Çox qısa yazı saxlanılmır
        if (!safe(false) { current.stop(); true }) recordFile?.delete()
        current.release()
    }

    @JavascriptInterface
    @Synchronized
    fun recordState(): String {
        val current = recorder
        val level = if (current == null) 0 else safe(0) {
            (Math.sqrt(current.maxAmplitude / 32767.0) * 100).toInt()
        }
        return JSONObject()
            .put("recording", current != null)
            .put("ms", if (current != null) SystemClock.elapsedRealtime() - recordStarted else 0L)
            .put("level", level)
            .put("playing", voiceName)
            .toString()
    }

    @JavascriptInterface
    fun recordings(): String = safe("[]") {
        val active = if (recorder != null) recordFile?.name else null
        val files = recordFolder().listFiles()?.filter { it.name != active }?.sortedByDescending { it.name } ?: emptyList()
        val result = JSONArray()
        files.forEach { file ->
            val length = durations.getOrPut(file.name) {
                safe(0L) {
                    val meta = MediaMetadataRetriever()
                    try {
                        meta.setDataSource(file.path)
                        meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L
                    } finally {
                        meta.release()
                    }
                }
            }
            result.put(
                JSONObject().put("name", file.name).put("size", file.length())
                    .put("date", file.lastModified()).put("duration", length)
            )
        }
        result.toString()
    }

    @JavascriptInterface
    @Synchronized
    fun recordPlay(name: String) {
        val file = recording(name) ?: return
        recordStop()
        recordStopPlay()
        MusicPlayer.pause()
        val player = MediaPlayer()
        val started = safe(false) {
            player.setDataSource(file.path)
            player.prepare()
            player.setOnCompletionListener { recordStopPlay() }
            player.start()
            true
        }
        if (started) {
            voice = player
            voiceName = name
        } else {
            player.release()
        }
    }

    @JavascriptInterface
    @Synchronized
    fun recordStopPlay() {
        voice?.release()
        voice = null
        voiceName = ""
    }

    @JavascriptInterface
    fun recordDelete(name: String) {
        if (name == voiceName) recordStopPlay()
        recording(name)?.delete()
    }

    // ---------------- Kompas ----------------

    private fun compassSensor(): Sensor? = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        ?: sensors.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)

    @JavascriptInterface
    fun compass(on: Boolean): Boolean {
        val sensor = compassSensor() ?: return false
        ui {
            sensors.unregisterListener(this)
            if (on) sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
        }
        return true
    }

    override fun onSensorChanged(event: SensorEvent) {
        val now = SystemClock.elapsedRealtime()
        if (now - headingSent < 120) return
        headingSent = now
        val rotation = FloatArray(9)
        val orientation = FloatArray(3)
        safe(Unit) {
            SensorManager.getRotationMatrixFromVector(rotation, event.values)
            SensorManager.getOrientation(rotation, orientation)
            val degrees = (Math.toDegrees(orientation[0].toDouble()) + 360) % 360
            js("onHeading", (Math.round(degrees * 10) / 10.0).toString())
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    // ---------------- Kamera ----------------

    @JavascriptInterface
    fun camera() {
        MusicPlayer.pause()
        open(Intent(activity, CameraActivity::class.java))
    }

    /** Ekran arxaya keçəndə mikrofon və sensor işləmir */
    fun pause() {
        recordStop()
        recordStopPlay()
        sensors.unregisterListener(this)
    }

    fun close() {
        pause()
        worker.shutdownNow()
    }

    companion object {
        const val REQUEST = 30
        const val DELETE = 31
    }
}
