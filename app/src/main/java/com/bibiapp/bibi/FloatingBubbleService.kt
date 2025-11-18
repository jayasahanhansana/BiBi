package com.bibiapp.bibi

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp

class FloatingBubbleService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var bubbleView: View
    private lateinit var params: WindowManager.LayoutParams
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private lateinit var imageReader: ImageReader
    private lateinit var handler: Handler

    private var initialX = 0
    private var initialY = 0
    private var initialTouchX = 0f
    private var initialTouchY = 0f

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val resultCode = intent?.getIntExtra("resultCode", Activity.RESULT_CANCELED)
        val data = intent?.getParcelableExtra<Intent>("data")

        if (resultCode != null && data != null) {
            val mediaProjectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjection = mediaProjectionManager.getMediaProjection(resultCode, data)
            setupVirtualDisplay()
        }
        return START_NOT_STICKY
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        handler = Handler(Looper.getMainLooper())

        val metrics = DisplayMetrics()
        windowManager.defaultDisplay.getMetrics(metrics)
        imageReader = ImageReader.newInstance(metrics.widthPixels, metrics.heightPixels, PixelFormat.RGBA_8888, 2)

        var extractedText by mutableStateOf("")
        var generatedReply by mutableStateOf("")
        var isBubbleExpanded by mutableStateOf(false)

        imageReader.setOnImageAvailableListener({ reader ->
            val image = reader.acquireLatestImage()
            if (image != null) {
                val planes = image.planes
                val buffer = planes[0].buffer
                val pixelStride = planes[0].pixelStride
                val rowStride = planes[0].rowStride
                val rowPadding = rowStride - pixelStride * image.width
                val bitmap = Bitmap.createBitmap(
                    image.width + rowPadding / pixelStride,
                    image.height,
                    Bitmap.Config.ARGB_8888
                )
                bitmap.copyPixelsFromBuffer(buffer)
                image.close()
                processScreenshot(bitmap) {
                    onTextExtracted?.invoke(it)
                }
            }
        }, handler)

        bubbleView = ComposeView(this).apply {
            setContent {
                FloatingBubble(
                    isExpanded = isBubbleExpanded,
                    onTap = { isBubbleExpanded = !isBubbleExpanded },
                    onCaptureScreenshot = {
                        isBubbleExpanded = false
                        captureScreenshot {
                            extractedText = it
                        }
                    },
                    extractedText = extractedText,
                    onExtractedTextChange = { extractedText = it },
                    generatedReply = generatedReply,
                    onGeneratedReplyChange = { generatedReply = it }
                )
            }
        }

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 100
        }

        windowManager.addView(bubbleView, params)

        bubbleView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - initialTouchX).toInt()
                    params.y = initialY + (event.rawY - initialTouchY).toInt()
                    windowManager.updateViewLayout(bubbleView, params)
                    true
                }
                else -> false
            }
        }
    }

    private fun setupVirtualDisplay() {
        val metrics = DisplayMetrics()
        windowManager.defaultDisplay.getMetrics(metrics)
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "ScreenCapture",
            metrics.widthPixels,
            metrics.heightPixels,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader.surface,
            null,
            null
        )
    }

    private var onTextExtracted: ((String) -> Unit)? = null

    private fun captureScreenshot(onTextExtracted: (String) -> Unit) {
        this.onTextExtracted = onTextExtracted
    }

    private fun processScreenshot(bitmap: Bitmap, onTextExtracted: (String) -> Unit) {
        val image = com.google.mlkit.vision.common.InputImage.fromBitmap(bitmap, 0)
        val recognizer = com.google.mlkit.vision.text.TextRecognition.getClient(com.google.mlkit.vision.text.latin.TextRecognizerOptions.Builder().build())
        recognizer.process(image)
            .addOnSuccessListener { visionText ->
                onTextExtracted(visionText.text)
            }
            .addOnFailureListener { e ->
                // Task failed with an exception
                e.printStackTrace()
            }
    }


    override fun onDestroy() {
        super.onDestroy()
        virtualDisplay?.release()
        mediaProjection?.stop()
        windowManager.removeView(bubbleView)
    }
}

@Composable
fun FloatingBubble(
    isExpanded: Boolean,
    onTap: () -> Unit,
    onCaptureScreenshot: () -> Unit,
    extractedText: String,
    onExtractedTextChange: (String) -> Unit,
    generatedReply: String,
    onGeneratedReplyChange: (String) -> Unit
) {
    var selectedReplyStyle by remember { mutableStateOf(ReplyStyle.FRIENDLY) }
    val coroutineScope = rememberCoroutineScope()

    Column {
        Box(
            modifier = Modifier
                .size(56.dp)
                .background(Color.Blue, CircleShape)
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { onTap() })
                }
        )
        if (isExpanded) {
            Column(modifier = Modifier.background(Color.White)) {
                Button(onClick = onCaptureScreenshot) {
                    Text(text = "Capture Screenshot")
                }
                Text(text = "Extracted Text:")
                Text(text = extractedText)
                ReplyStyleDropdown(
                    selectedStyle = selectedReplyStyle,
                    onStyleSelected = { selectedReplyStyle = it }
                )
                Button(onClick = {
                    coroutineScope.launch {
                        val prompt = "${selectedReplyStyle.prompt}\n\n$extractedText"
                        onGeneratedReplyChange(GeminiPro.getResponse(prompt))
                    }
                }) {
                    Text(text = "Generate Reply")
                }
                Text(text = "Generated Reply:")
                Text(text = generatedReply)
                val context = androidx.compose.ui.platform.LocalContext.current
                Button(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    val clip = android.content.ClipData.newPlainText("Copied Text", generatedReply)
                    clipboard.setPrimaryClip(clip)
                    android.widget.Toast.makeText(context, "Copied to clipboard", android.widget.Toast.LENGTH_SHORT).show()
                }) {
                    Text(text = "Copy to Clipboard")
                }
            }
        }
    }
}

@Composable
fun ReplyStyleDropdown(
    selectedStyle: ReplyStyle,
    onStyleSelected: (ReplyStyle) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        Button(onClick = { expanded = true }) {
            Text(text = selectedStyle.displayName)
        }
        androidx.compose.material3.DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            ReplyStyle.values().forEach { style ->
                androidx.compose.material3.DropdownMenuItem(
                    onClick = {
                        onStyleSelected(style)
                        expanded = false
                    },
                    text = { Text(text = style.displayName) }
                )
            }
        }
    }
}