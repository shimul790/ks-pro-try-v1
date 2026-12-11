package com.kspro.connect

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun PhotoFaceStudio(onCheck: (android.graphics.Bitmap) -> Unit, transferStatus: String, shareDiagnostics: () -> Unit) {
    val context = LocalContext.current
    var photo by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var message by remember { mutableStateOf("Choose a photo to preview it on the KS Pro portrait display.") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                photo = BitmapFactory.decodeStream(stream)
            }
            message = if (photo != null) "Photo loaded · 410 × 502 preview" else "Could not read this image. Try another photo."
        } catch (e: Exception) {
            photo = null
            message = "Image could not be opened: ${e.message ?: "unknown error"}"
        }
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF070A12)).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("PHOTO WATCH FACE", color = Color(0xFF62E6D5), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text("Make it yours", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier.fillMaxHeight().aspectRatio(410f / 502f)
                    .background(Color(0xFF111827), RoundedCornerShape(28.dp))
            ) {
                val bitmap = photo
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "Custom watch face photo preview",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    Column(
                        Modifier.align(Alignment.Center).padding(top = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("10:08", color = Color.White, fontSize = 42.sp, fontWeight = FontWeight.Light)
                        Text("MON  ·  24 MAR", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }
                } else {
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("KS", color = Color(0xFF62E6D5), fontSize = 42.sp, fontWeight = FontWeight.Bold)
                        Text("PHOTO FACE", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text("410 × 502", color = Color.LightGray, fontSize = 10.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(message, color = Color.LightGray, fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))
        Button(onClick = { picker.launch("image/*") }, modifier = Modifier.fillMaxWidth()) {
            Text(if (photo == null) "Choose photo" else "Change photo")
        }
        OutlinedButton(onClick = { photo = null; message = "Choose a photo to preview it on the KS Pro portrait display." }, modifier = Modifier.fillMaxWidth()) {
            Text("Clear preview")
        }
        Spacer(Modifier.height(8.dp))
        Button(onClick = { photo?.let(onCheck) }, enabled = photo != null, modifier = Modifier.fillMaxWidth()) {
            Text("Encode UFACE 410 × 502")
        }
        Text(transferStatus, color = Color(0xFF9CE9DE), fontSize = 11.sp)
        Text(
            "This creates the 410×502 main + thumbnail UFACE payload locally. No image data is transmitted to the watch yet.",
            color = Color(0xFFFFC978), fontSize = 11.sp
        )
        OutlinedButton(onClick = shareDiagnostics, modifier = Modifier.fillMaxWidth()) {
            Text("Create / share error report")
        }
    }
}
