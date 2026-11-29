package com.sphone.os

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.TotalCaptureResult
import android.media.ExifInterface
import android.media.ImageReader
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.util.Size
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.OrientationEventListener
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayInputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** S Phone Kamera: şəkil çəkir (fləş, taymer, tor, 1×/2× böyütmə, ön və arxa kamera). Video sistem kamerasında açılır. */
class CameraActivity : Activity() {

    private lateinit var manager: CameraManager
    private lateinit var texture: TextureView
    private lateinit var thumb: ImageView
    private lateinit var countdown: TextView
    private lateinit var notice: TextView
    private lateinit var shutterFlash: View
    private lateinit var grid: GridLines
    private lateinit var flashChip: TextView
    private lateinit var timerChip: TextView
    private lateinit var gridChip: TextView
    private val zoomChips = mutableListOf<Pair<Float, TextView>>()

    private val main = Handler(Looper.getMainLooper())
    private var thread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var preview: CaptureRequest.Builder? = null
    private var reader: ImageReader? = null
    private var characteristics: CameraCharacteristics? = null
    private var surface: Surface? = null
    private var rotationWatch: OrientationEventListener? = null

    private var facing = CameraCharacteristics.LENS_FACING_BACK
    private var previewSize = Size(1440, 1080)
    private var deviceDegrees = 0
    private var flashOn = false
    private var timerSeconds = 0
    private var zoom = 1f
    private var torch = false
    private var asked = false
    private var running = false
    private var opening = false
    @Volatile private var busy = false
    private var downX = 0f
    private var downY = 0f

    private val release = Runnable { busy = false }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        manager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        setContentView(buildScreen())
        rotationWatch = object : OrientationEventListener(this) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees != ORIENTATION_UNKNOWN) deviceDegrees = (degrees + 45) / 90 * 90 % 360
            }
        }
    }

    // ---------------- Görünüş ----------------

    private fun round(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun chip(text: String, action: () -> Unit) = TextView(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        background = round(0x33FFFFFF, 20)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        minWidth = dp(44)
        setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            action()
        }
    }

    private fun row(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        views.forEach {
            val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            params.marginStart = dp(6)
            params.marginEnd = dp(6)
            addView(it, params)
        }
    }

    private fun spread(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        views.forEach { view ->
            val cell = FrameLayout(this@CameraActivity)
            val size = view.layoutParams ?: ViewGroup.LayoutParams(dp(56), dp(56))
            cell.addView(view, FrameLayout.LayoutParams(size.width, size.height, Gravity.CENTER))
            addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun buildScreen(): View {
        val screen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }
        screen.setOnApplyWindowInsetsListener { view, insets ->
            @Suppress("DEPRECATION")
            var top = insets.systemWindowInsetTop
            @Suppress("DEPRECATION")
            var bottom = insets.systemWindowInsetBottom
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                top = bars.top
                bottom = bars.bottom
            }
            if (Build.VERSION.SDK_INT >= 28) top = maxOf(top, insets.displayCutout?.safeInsetTop ?: 0)
            view.setPadding(0, top, 0, bottom)
            insets
        }

        flashChip = chip("⚡ Bağlı") {
            flashOn = !flashOn
            flashChip.text = if (flashOn) "⚡ Açıq" else "⚡ Bağlı"
            flashChip.setTextColor(if (flashOn) YELLOW else Color.WHITE)
        }
        timerChip = chip("⏱ 0") {
            timerSeconds = when (timerSeconds) { 0 -> 3; 3 -> 10; else -> 0 }
            timerChip.text = "⏱ $timerSeconds"
            timerChip.setTextColor(if (timerSeconds > 0) YELLOW else Color.WHITE)
        }
        gridChip = chip("▦ Tor") {
            grid.visibility = if (grid.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            gridChip.setTextColor(if (grid.visibility == View.VISIBLE) YELLOW else Color.WHITE)
        }
        val close = chip("✕") { finish() }
        screen.addView(row(flashChip, timerChip, gridChip, close), LinearLayout.LayoutParams(-1, dp(58)))

        val metrics = resources.displayMetrics
        // 4:3 görüntü: ekran qısadırsa en də kiçilir ki, düymələrə yer qalsın
        val height = minOf(metrics.widthPixels * 4 / 3, metrics.heightPixels - dp(290))
        val width = height * 3 / 4
        val frame = FrameLayout(this)
        texture = TextureView(this)
        texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) = openCamera()
            override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) = Unit
            override fun onSurfaceTextureDestroyed(s: SurfaceTexture) = true
            override fun onSurfaceTextureUpdated(s: SurfaceTexture) = Unit
        }
        frame.addView(texture, FrameLayout.LayoutParams(-1, -1))
        grid = GridLines(this).apply { visibility = View.GONE }
        frame.addView(grid, FrameLayout.LayoutParams(-1, -1))
        shutterFlash = View(this).apply {
            setBackgroundColor(Color.BLACK)
            alpha = 0f
        }
        frame.addView(shutterFlash, FrameLayout.LayoutParams(-1, -1))
        countdown = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 96f
            gravity = Gravity.CENTER
            setShadowLayer(18f, 0f, 0f, Color.BLACK)
        }
        frame.addView(countdown, FrameLayout.LayoutParams(-1, -1))
        notice = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(dp(28), 0, dp(28), 0)
            visibility = View.GONE
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            }
        }
        frame.addView(notice, FrameLayout.LayoutParams(-1, -1))
        screen.addView(frame, LinearLayout.LayoutParams(width, height).apply { gravity = Gravity.CENTER_HORIZONTAL })

        val middle = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        listOf(1f, 2f).forEach { value ->
            val view = chip("${value.toInt()}×") { setZoom(value) }
            zoomChips.add(value to view)
        }
        middle.addView(row(zoomChips[0].second, zoomChips[1].second))
        val photoMode = chip("FOTO") {}.apply {
            background = null
            setTextColor(YELLOW)
        }
        val videoMode = chip("VİDEO ↗") { openVideo() }.apply { background = null }
        middle.addView(row(photoMode, videoMode))
        screen.addView(middle, LinearLayout.LayoutParams(-1, 0, 1f))

        thumb = ImageView(this).apply {
            layoutParams = ViewGroup.LayoutParams(dp(56), dp(56))
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = round(0x33FFFFFF, 16)
            contentDescription = "Qalereya"
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(16).toFloat())
                }
            }
            clipToOutline = true
            setOnClickListener { openGallery() }
        }
        val shutter = Shutter(this).apply {
            layoutParams = ViewGroup.LayoutParams(dp(82), dp(82))
            contentDescription = "Şəkil çək"
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                shoot()
            }
        }
        val flip = chip("⟲") { switchCamera() }.apply {
            textSize = 24f
            layoutParams = ViewGroup.LayoutParams(dp(56), dp(56))
            background = round(0x33FFFFFF, 28)
            setPadding(0, 0, 0, 0)
            contentDescription = "Kameranı dəyiş"
        }
        screen.addView(spread(thumb, shutter, flip), LinearLayout.LayoutParams(-1, dp(100)))

        // Ev xətti: yuxarı sürüşdürəndə kameradan çıxır (Android jestləri açıqdırsa sistem öz xəttini göstərir)
        val bar = View(this).apply {
            background = round(Color.WHITE, 3)
            visibility = if (Gestures.system(this@CameraActivity)) View.INVISIBLE else View.VISIBLE
        }
        val holder = FrameLayout(this)
        holder.addView(bar, FrameLayout.LayoutParams(dp(134), dp(5), Gravity.CENTER))
        screen.addView(holder, LinearLayout.LayoutParams(-1, dp(26)))
        setZoomChips()
        return screen
    }

    /** Kənardan içəri və ya aşağıdan yuxarı sürüşdürmə kameradan çıxır */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val width = resources.displayMetrics.widthPixels
        val height = window.decorView.height
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
            }
            MotionEvent.ACTION_UP -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                val side = (downX <= dp(24) && dx > dp(60)) || (downX >= width - dp(24) && dx < -dp(60))
                val home = downY >= height - dp(70) && dy < -dp(40) && -dy > Math.abs(dx)
                if (side && Math.abs(dx) > Math.abs(dy) || home) {
                    val cancel = MotionEvent.obtain(event)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    finish()
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(event)
    }

    // ---------------- Həyat dövrü ----------------

    private fun needed(): Array<String> =
        if (Build.VERSION.SDK_INT >= 29) arrayOf(Manifest.permission.CAMERA)
        else arrayOf(Manifest.permission.CAMERA, Manifest.permission.WRITE_EXTERNAL_STORAGE)

    private fun allowed() = needed().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    override fun onResume() {
        super.onResume()
        running = true
        busy = false
        thread = HandlerThread("camera").also {
            it.start()
            cameraHandler = Handler(it.looper)
        }
        rotationWatch?.enable()
        if (allowed()) {
            notice.visibility = View.GONE
            if (texture.isAvailable) openCamera()
        } else if (!asked) {
            asked = true
            requestPermissions(needed(), 1)
        } else {
            showNotice("Kamera icazəsi verilməyib.\nİcazə vermək üçün buraya toxunun → İcazələr")
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (allowed()) {
            notice.visibility = View.GONE
            if (running && texture.isAvailable) openCamera()
        } else {
            showNotice("Kamera icazəsi verilməyib.\nİcazə vermək üçün buraya toxunun → İcazələr")
        }
    }

    override fun onPause() {
        running = false
        main.removeCallbacksAndMessages(null)
        countdown.text = ""
        rotationWatch?.disable()
        closeCamera()
        thread?.quitSafely()
        thread = null
        cameraHandler = null
        super.onPause()
    }

    /** Kamera xətaları arxa axından da gələ bilər */
    private fun showNotice(text: String) = runOnUiThread {
        notice.text = text
        notice.visibility = View.VISIBLE
    }

    // ---------------- Kamera ----------------

    private fun largest(sizes: Array<Size>, limit: Int): Size {
        val fitting = sizes.filter { it.width <= limit }.ifEmpty { sizes.toList() }
        val fourThree = fitting.filter { Math.abs(it.width * 3 - it.height * 4) <= it.height / 20 }
        return (fourThree.ifEmpty { fitting }).maxByOrNull { it.width.toLong() * it.height }!!
    }

    @SuppressLint("MissingPermission")
    private fun openCamera() {
        if (!running || opening || device != null || !allowed()) return
        val handler = cameraHandler ?: return
        try {
            val ids = manager.cameraIdList
            val id = ids.firstOrNull {
                manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == facing
            } ?: ids.firstOrNull() ?: return showNotice("Kamera tapılmadı")
            val info = manager.getCameraCharacteristics(id)
            characteristics = info
            val map = info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                ?: return showNotice("Kamera açıla bilmədi")
            val photo = largest(map.getOutputSizes(ImageFormat.JPEG), Int.MAX_VALUE)
            previewSize = largest(map.getOutputSizes(SurfaceTexture::class.java), 1920)
            reader = ImageReader.newInstance(photo.width, photo.height, ImageFormat.JPEG, 2).apply {
                setOnImageAvailableListener({ source -> receive(source) }, handler)
            }
            opening = true
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    opening = false
                    if (!running) {
                        camera.close()
                        return
                    }
                    device = camera
                    startPreview(camera)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    opening = false
                    camera.close()
                    device = null
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    opening = false
                    camera.close()
                    device = null
                    showNotice("Kamera açıla bilmədi")
                }
            }, handler)
        } catch (e: Exception) {
            opening = false
            showNotice("Kamera açıla bilmədi")
        }
    }

    @Suppress("DEPRECATION")
    private fun startPreview(camera: CameraDevice) {
        val image = reader ?: return
        val view = texture.surfaceTexture ?: return
        try {
            view.setDefaultBufferSize(previewSize.width, previewSize.height)
            val target = Surface(view)
            surface = target
            camera.createCaptureSession(listOf(target, image.surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(ready: CameraCaptureSession) {
                    if (device == null) return
                    session = ready
                    try {
                        preview = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(target) }
                        refresh()
                    } catch (e: Exception) {
                        showNotice("Kamera açıla bilmədi")
                    }
                }

                override fun onConfigureFailed(failed: CameraCaptureSession) {
                    showNotice("Kamera açıla bilmədi")
                }
            }, cameraHandler)
        } catch (e: Exception) {
            showNotice("Kamera açıla bilmədi")
        }
    }

    private fun configure(request: CaptureRequest.Builder) {
        val info = characteristics ?: return
        request.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
        val focus = info.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
        if (focus?.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE) == true) {
            request.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        }
        request.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
        request.set(CaptureRequest.FLASH_MODE, if (torch) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
        val sensor: Rect = info.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return
        val most = info.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f
        val factor = zoom.coerceIn(1f, maxOf(1f, most))
        val w = (sensor.width() / factor).toInt()
        val h = (sensor.height() / factor).toInt()
        val left = (sensor.width() - w) / 2
        val top = (sensor.height() - h) / 2
        request.set(CaptureRequest.SCALER_CROP_REGION, Rect(left, top, left + w, top + h))
    }

    private fun refresh() {
        val request = preview ?: return
        try {
            configure(request)
            session?.setRepeatingRequest(request.build(), null, cameraHandler)
        } catch (e: Exception) {
            // Kamera bu anda bağlanırsa, növbəti açılışda yenidən qurulur
        }
    }

    private fun closeCamera() {
        try {
            session?.close()
            device?.close()
            reader?.close()
            surface?.release()
        } catch (e: Exception) {
            // Artıq bağlanıb
        }
        session = null
        device = null
        reader = null
        surface = null
        preview = null
        torch = false
        opening = false
    }

    private fun switchCamera() {
        if (busy || opening) return
        facing = if (facing == CameraCharacteristics.LENS_FACING_BACK) CameraCharacteristics.LENS_FACING_FRONT
        else CameraCharacteristics.LENS_FACING_BACK
        zoom = 1f
        setZoomChips()
        closeCamera()
        openCamera()
    }

    private fun setZoom(value: Float) {
        zoom = value
        setZoomChips()
        refresh()
    }

    private fun setZoomChips() = zoomChips.forEach { (value, view) ->
        view.setTextColor(if (value == zoom) YELLOW else Color.WHITE)
    }

    // ---------------- Şəkil çəkmək ----------------

    private fun shoot() {
        if (busy || session == null) return
        busy = true
        var left = timerSeconds
        val tick = object : Runnable {
            override fun run() {
                if (left > 0) {
                    countdown.text = left.toString()
                    left--
                    main.postDelayed(this, 1000)
                } else {
                    countdown.text = ""
                    capture()
                }
            }
        }
        tick.run()
    }

    private fun capture() {
        val hasFlash = characteristics?.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        // Cavab gəlməsə düymə kilidli qalmır
        main.postDelayed(release, 8000)
        if (flashOn && hasFlash) {
            torch = true
            refresh()
            main.postDelayed({ still() }, 800)
        } else {
            still()
        }
    }

    private fun still() {
        val camera = device
        val image = reader
        val current = session
        if (camera == null || image == null || current == null) {
            busy = false
            return
        }
        try {
            val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
            request.addTarget(image.surface)
            configure(request)
            val sensor = characteristics?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            val turn = if (facing == CameraCharacteristics.LENS_FACING_FRONT) -deviceDegrees else deviceDegrees
            request.set(CaptureRequest.JPEG_ORIENTATION, (sensor + turn + 360) % 360)
            request.set(CaptureRequest.JPEG_QUALITY, 95.toByte())
            current.capture(request.build(), object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(s: CameraCaptureSession, r: CaptureRequest, result: TotalCaptureResult) {
                    torch = false
                    refresh()
                }

                override fun onCaptureFailed(s: CameraCaptureSession, r: CaptureRequest, failure: CaptureFailure) {
                    torch = false
                    refresh()
                    busy = false
                    toast("Şəkil çəkilmədi")
                }
            }, cameraHandler)
            shutterFlash.alpha = 0.85f
            shutterFlash.animate().alpha(0f).setDuration(260).start()
        } catch (e: Exception) {
            busy = false
            toast("Şəkil çəkilmədi")
        }
    }

    private fun receive(source: ImageReader) {
        try {
            val image = source.acquireNextImage() ?: return
            val bytes = try {
                val buffer = image.planes[0].buffer
                ByteArray(buffer.remaining()).also { buffer.get(it) }
            } finally {
                image.close()
            }
            save(bytes)
        } catch (e: Exception) {
            toast("Şəkil saxlanılmadı")
        }
        main.removeCallbacks(release)
        busy = false
    }

    @Suppress("DEPRECATION")
    private fun save(bytes: ByteArray) {
        val name = "SPhone_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date()) + ".jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put("datetaken", System.currentTimeMillis())
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "DCIM/S Phone")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            } else {
                val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "S Phone")
                folder.mkdirs()
                put(MediaStore.Images.Media.DATA, File(folder, name).path)
            }
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("insert")
        try {
            contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
            if (Build.VERSION.SDK_INT >= 29) {
                val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                contentResolver.update(uri, done, null, null)
            }
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            throw e
        }
        showThumb(bytes)
    }

    private fun showThumb(bytes: ByteArray) {
        val options = BitmapFactory.Options().apply { inSampleSize = 16 }
        var bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return
        val degrees = when (ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees != 0f) {
            val matrix = Matrix().apply { postRotate(degrees) }
            bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }
        runOnUiThread { thumb.setImageBitmap(bitmap) }
    }

    private fun openGallery() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.OPEN, "gallery")
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finish()
    }

    private fun openVideo() {
        try {
            startActivity(Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA))
        } catch (e: Exception) {
            toast("Video kamerası tapılmadı")
        }
    }

    private fun toast(message: String) = runOnUiThread { Toast.makeText(this, message, Toast.LENGTH_SHORT).show() }

    /** Dairəvi çəkmə düyməsi */
    private class Shutter(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            isClickable = true
        }

        override fun onDraw(canvas: Canvas) {
            val x = width / 2f
            val y = height / 2f
            val radius = minOf(x, y)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = radius * 0.09f
            paint.color = Color.WHITE
            canvas.drawCircle(x, y, radius * 0.93f, paint)
            paint.style = Paint.Style.FILL
            paint.color = if (isPressed) Color.LTGRAY else Color.WHITE
            canvas.drawCircle(x, y, radius * (if (isPressed) 0.7f else 0.77f), paint)
        }

        override fun drawableStateChanged() {
            super.drawableStateChanged()
            invalidate()
        }
    }

    /** Kompozisiya üçün üçdəbir xətləri */
    private class GridLines(context: Context) : View(context) {
        private val paint = Paint().apply {
            color = 0x66FFFFFF
            strokeWidth = 2f
        }

        override fun onDraw(canvas: Canvas) {
            for (i in 1..2) {
                val x = width * i / 3f
                val y = height * i / 3f
                canvas.drawLine(x, 0f, x, height.toFloat(), paint)
                canvas.drawLine(0f, y, width.toFloat(), y, paint)
            }
        }
    }

    private companion object {
        val YELLOW = Color.rgb(255, 212, 38)
    }
}
