package com.example.cameraimplementation

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.google.accompanist.permissions.shouldShowRationale
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.Executor

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun CameraScreen(){
    val cameraStatePermission = rememberPermissionState(android.Manifest.permission.CAMERA)
    when{
        cameraStatePermission.status.isGranted -> {
            CameraContent()
        }
        cameraStatePermission.status.shouldShowRationale ->{
            PermissionRationaleScreen(onRequestPermission = { cameraStatePermission.launchPermissionRequest() })
        }
        else ->{
            LaunchedEffect(Unit) {
                cameraStatePermission.launchPermissionRequest()
            }
            PermissionRationaleScreen(
                onRequestPermission = { cameraStatePermission.launchPermissionRequest() }
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────
// PermissionRationaleScreen
// Shown when camera permission is not yet granted
// ─────────────────────────────────────────────────────────────
@Composable
fun PermissionRationaleScreen(onRequestPermission : ()-> Unit){
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0A0A)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(32.dp)
        ) {
            Text(
                text = "📷",
                style = MaterialTheme.typography.displayLarge
            )
            Text(
                text = "Camera Access Required",
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White
            )
            Text(
                text = "This app needs camera access to capture photos.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.Gray
            )
            Button(
                onClick = onRequestPermission,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Grant Permission", color = Color.Black)
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────
// CameraContent — The actual camera experience
// ─────────────────────────────────────────────────────────────
@Composable
fun CameraContent() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // ── State ──────────────────────────────────────────────────
    // Which camera lens is active (back = 0, front = 1)
    var lensFacing by remember { mutableStateOf(CameraSelector.LENS_FACING_BACK) }

    // Holds the ImageCapture use case so we can call takePicture()
    var imageCaptureUseCase by remember { mutableStateOf<ImageCapture?>(null) }

    // Flash animation trigger: scales the shutter ring briefly on capture
    var isCapturing by remember { mutableStateOf(false) }

    // Last captured photo URI as a string for toast display
    var lastPhotoMessage by remember { mutableStateOf("") }

    // The main executor for camera callbacks (runs on main thread)
    val executor = remember { ContextCompat.getMainExecutor(context) }

    // ── Camera Setup ───────────────────────────────────────────
    // PreviewView: Android View that renders the camera preview surface.
    // We create it once and reuse it — recreating it causes flicker.
    val previewView = remember {
        PreviewView(context).apply {
            // PERFORMANCE FILL means the preview fills the view, may crop edges
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    // LaunchedEffect re-runs whenever lensFacing changes (camera flip)
    LaunchedEffect(lensFacing) {
        startCamera(
            context = context,
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            lensFacing = lensFacing,
            executor = executor,
            onImageCaptureReady = { imageCapture ->
                // Store the use case so our button can trigger capture
                imageCaptureUseCase = imageCapture
            }
        )
    }

    // ── Shutter animation ──────────────────────────────────────
    // Animate the capture button scale down on press, then back up
    val shutterScale by animateFloatAsState(
        targetValue = if (isCapturing) 0.85f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "shutterScale"
    )

    // ── UI Layout ──────────────────────────────────────────────
    Box(modifier = Modifier.fillMaxSize()) {

        // ── Camera Preview ──────────────────────────────────────
        // AndroidView bridges the Compose world with Android Views.
        // PreviewView is not a Composable, so we wrap it here.
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize()
        )

        // ── Top Bar: Camera flip button ─────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 56.dp, start = 16.dp, end = 16.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.End
        ) {
            IconButton(
                onClick = {
                    // Toggle between front and back camera
                    lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK)
                        CameraSelector.LENS_FACING_FRONT
                    else
                        CameraSelector.LENS_FACING_BACK
                },
                modifier = Modifier
                    .size(48.dp)
                    .background(Color.Black.copy(alpha = 0.4f), CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Flip Camera",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        // ── Bottom Controls ─────────────────────────────────────
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Color.Black.copy(alpha = 0.5f))
                .navigationBarsPadding()
                .padding(vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Status message (shown briefly after capture)
            AnimatedVisibility(
                visible = lastPhotoMessage.isNotEmpty(),
                enter = fadeIn() + slideInVertically(),
                exit = fadeOut()
            ) {
                Text(
                    text = lastPhotoMessage,
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            // ── Shutter Button ──────────────────────────────────
            // Outer ring + inner circle — classic camera shutter design
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .scale(shutterScale)
                    .size(80.dp)
                    .border(3.dp, Color.White, CircleShape)
                    .clickable(enabled = imageCaptureUseCase != null) {
                        isCapturing = true
                        takePhoto(
                            context = context,
                            imageCapture = imageCaptureUseCase!!,
                            executor = executor,
                            onSuccess = { uri ->
                                isCapturing = false
                                lastPhotoMessage = "✓ Saved to gallery"
                                Toast.makeText(context, "Photo saved!", Toast.LENGTH_SHORT).show()
                            },
                            onError = { exception ->
                                isCapturing = false
                                lastPhotoMessage = "✗ Capture failed"
                                Log.e("CameraX", "Photo capture failed", exception)
                            }
                        )
                    }
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                )
            }
        }
    }

    // Auto-clear status message after 3 seconds
    LaunchedEffect(lastPhotoMessage) {
        if (lastPhotoMessage.isNotEmpty()) {
            delay(3000)
            lastPhotoMessage = ""
        }
    }
}

// ─────────────────────────────────────────────────────────────
// startCamera()
//
// This is the core CameraX setup function. It:
// 1. Gets the ProcessCameraProvider (async)
// 2. Creates Preview and ImageCapture use cases
// 3. Selects the camera lens
// 4. Binds everything to the lifecycle
// ─────────────────────────────────────────────────────────────
fun startCamera(
    context: Context,
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    previewView: PreviewView,
    lensFacing: Int,
    executor: Executor,
    onImageCaptureReady: (ImageCapture) -> Unit
) {
    // Step 1: Get the camera provider future
    // This is asynchronous — camera hardware setup takes time
    val cameraProviderFuture = ProcessCameraProvider.getInstance(context)

    cameraProviderFuture.addListener({
        // Step 2: Get the actual provider once ready
        val cameraProvider = cameraProviderFuture.get()

        // Step 3: Build the Preview use case
        // Preview connects to PreviewView's SurfaceProvider to display frames
        val preview = Preview.Builder()
            .build()
            .also { it.setSurfaceProvider(previewView.surfaceProvider) }

        // Step 4: Build the ImageCapture use case
        // MINIMIZE_LATENCY = faster shutter at the cost of some quality
        val imageCapture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()

        // Step 5: Select camera (front or back)
        val cameraSelector = CameraSelector.Builder()
            .requireLensFacing(lensFacing)
            .build()

        try {
            // Step 6: CRITICAL — unbind before rebinding
            // If you don't do this, you'll get IllegalStateException
            cameraProvider.unbindAll()

            // Step 7: Bind use cases to lifecycle
            // CameraX will now automatically open/close camera with the lifecycle
            cameraProvider.bindToLifecycle(
                lifecycleOwner,
                cameraSelector,
                preview,
                imageCapture
            )

            // Step 8: Pass ImageCapture back so the UI can trigger photos
            onImageCaptureReady(imageCapture)

        } catch (e: Exception) {
            Log.e("CameraX", "Use case binding failed", e)
        }

    }, executor)
}

// ─────────────────────────────────────────────────────────────
// takePhoto()
//
// Triggers image capture and saves to MediaStore (gallery).
// Uses OutputFileOptions to define WHERE the photo is saved.
// ─────────────────────────────────────────────────────────────
fun takePhoto(
    context: Context,
    imageCapture: ImageCapture,
    executor: Executor,
    onSuccess: (android.net.Uri?) -> Unit,
    onError: (ImageCaptureException) -> Unit
) {
    // Build the filename using timestamp for uniqueness
    val name = SimpleDateFormat("yyyy-MM-dd-HH-mm-ss-SSS", Locale.US)
        .format(System.currentTimeMillis())

    // ContentValues describe the file metadata for MediaStore
    val contentValues = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
        // API 29+ → save to Pictures/CameraXApp folder in gallery
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P) {
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/CameraXApp")
        }
    }

    // OutputFileOptions tells CameraX where to save the photo
    // We use MediaStore.Images.Media.EXTERNAL_CONTENT_URI so it shows in gallery
    val outputOptions = ImageCapture.OutputFileOptions.Builder(
        context.contentResolver,
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        contentValues
    ).build()

    // Actually capture the image
    imageCapture.takePicture(
        outputOptions,
        executor,
        object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                onSuccess(outputFileResults.savedUri)
            }

            override fun onError(exception: ImageCaptureException) {
                onError(exception)
            }
        }
    )
}