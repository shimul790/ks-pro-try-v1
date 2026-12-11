package com.kspro.connect

import android.Manifest
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat

private val bg = Color(0xFF070A12)
private val panel = Color(0xFF121827)
private val mint = Color(0xFF62E6D5)

data class Face(val name: String, val kind: String, val color: Color, val animated: Boolean = false)
private val faces = listOf(
    Face("Midnight", "Digital", Color(0xFF62E6D5)), Face("Solar Flare", "Digital", Color(0xFFFFB547)),
    Face("Rose Gold", "Analog", Color(0xFFE9A6A6)), Face("Arctic", "Analog", Color(0xFF8BD8FF)),
    Face("Neon Pulse", "Neon", Color(0xFFB58CFF), true), Face("Cyber Grid", "Neon", Color(0xFF43F5E4), true),
    Face("Inferno", "Animated", Color(0xFFFF654F), true), Face("Ocean Wave", "Animated", Color(0xFF38BDF8), true),
    Face("Violet Orbit", "Animated", Color(0xFFC084FC), true), Face("Lime Circuit", "Neon", Color(0xFFB5F36D), true),
    Face("Minimal White", "Minimal", Color(0xFFE8EDF5)), Face("Carbon", "Digital", Color(0xFF9CA3AF)),
    Face("Sapphire", "Analog", Color(0xFF5598FF)), Face("Emerald", "Analog", Color(0xFF42D6A4)),
    Face("Amber Classic", "Analog", Color(0xFFFFC36A)), Face("Pink Motion", "Animated", Color(0xFFFF70B8), true),
    Face("Graphite", "Minimal", Color(0xFFB0BEC5)), Face("Aurora", "Animated", Color(0xFF70E1C1), true),
    Face("Redline", "Digital", Color(0xFFFF5252)), Face("Ice Blue", "Digital", Color(0xFF80DEEA)),
    Face("Golden Gear", "Animated", Color(0xFFFFD166), true), Face("Matrix", "Neon", Color(0xFF00E676), true),
    Face("Lavender", "Minimal", Color(0xFFD0B4FF)), Face("Stealth", "Minimal", Color(0xFF64748B))
)

class MainActivity : ComponentActivity() {
    private var gatt: BluetoothGatt? = null
    private val devices = mutableStateListOf<BluetoothDevice>()
    private var connection by mutableStateOf("Not connected")
    private var scanning by mutableStateOf(false)
    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(type: Int, result: ScanResult) {
            val d = result.device
            if (devices.none { it.address == d.address }) devices.add(d)
        }
        override fun onScanFailed(code: Int) { scanning = false; connection = "Scan failed: $code" }
    }
    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it.values.all { granted -> granted }) startScan() else connection = "Bluetooth permission required"
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AppScreen(connection, scanning, devices, ::requestScan, ::connectWatch) }
    }
    private fun requestScan() {
        val required = if (Build.VERSION.SDK_INT >= 31)
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        val missing = required.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) startScan() else permissionRequest.launch(missing.toTypedArray())
    }
    @Suppress("MissingPermission")
    private fun startScan() {
        val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        if (adapter == null || !adapter.isEnabled) { connection = "Please turn Bluetooth on"; return }
        devices.clear(); scanning = true; connection = "Scanning for nearby BLE devices…"
        adapter.bluetoothLeScanner?.startScan(scanCallback)
        window.decorView.postDelayed({
            try { adapter.bluetoothLeScanner?.stopScan(scanCallback) } catch (_: Exception) {}
            scanning = false
            connection = if (devices.isEmpty()) "No BLE devices found. Keep watch awake and nearby." else "Found ${devices.size} device(s)"
        }, 12000)
    }
    @Suppress("MissingPermission")
    private fun connectWatch(device: BluetoothDevice) {
        connection = "Connecting to watch…"
        gatt?.close()
        gatt = device.connectGatt(this, false, object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                runOnUiThread {
                    connection = if (newState == BluetoothProfile.STATE_CONNECTED) "Connected: ${device.name ?: device.address}" else "Disconnected (code $status)"
                    if (newState == BluetoothProfile.STATE_CONNECTED) g.discoverServices()
                }
            }
            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                runOnUiThread { connection = if (status == BluetoothGatt.GATT_SUCCESS) "Connected · ${g.services.size} GATT services discovered" else "Connected; service discovery failed" }
            }
        }, BluetoothDevice.TRANSPORT_LE)
    }
    override fun onDestroy() { gatt?.close(); super.onDestroy() }
}

@Composable
private fun AppScreen(connection: String, scanning: Boolean, devices: List<BluetoothDevice>, scan: () -> Unit, connect: (BluetoothDevice) -> Unit) {
    var page by remember { mutableStateOf("Studio") }
    var selected by remember { mutableIntStateOf(0) }
    var filter by remember { mutableStateOf("All") }
    val face = faces[selected]
    MaterialTheme(colorScheme = darkColorScheme(primary = mint, background = bg, surface = panel)) {
        Column(Modifier.fillMaxSize().background(bg).padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text("KS PRO CONNECT", color = mint, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Text("Your watch. Your style.", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Studio", "Connect").forEach { tab -> FilterChip(selected = page == tab, onClick = { page = tab }, label = { Text(tab) }) }
            }
            if (page == "Studio") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    FacePreview(face, Modifier.fillMaxWidth(0.66f).aspectRatio(1f))
                }
                Text(face.name + if (face.animated) " · Animated" else " · " + face.kind, color = Color.White, fontWeight = FontWeight.Bold)
                Text("24 square watch-face concepts · live preview", color = Color.Gray, fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf("All", "Digital", "Analog", "Neon", "Animated", "Minimal").forEach { category ->
                        FilterChip(selected = filter == category, onClick = { filter = category }, label = { Text(category, fontSize = 10.sp) })
                    }
                }
                LazyVerticalGrid(columns = GridCells.Fixed(3), modifier = Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(faces.indices.filter { filter == "All" || faces[it].kind == filter || (filter == "Animated" && faces[it].animated) }) { index ->
                        Column(Modifier.clickable { selected = index }.border(if (selected == index) 2.dp else 1.dp, if (selected == index) mint else Color(0xFF263246), RoundedCornerShape(12.dp)).padding(6.dp)) {
                            FacePreview(faces[index], Modifier.fillMaxWidth().aspectRatio(1f))
                            Text(faces[index].name, color = Color.White, fontSize = 10.sp, maxLines = 1)
                        }
                    }
                }
                Button(onClick = { page = "Connect" }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Upload, null); Spacer(Modifier.width(8.dp)); Text("Connect watch")
                }
            } else {
                Card(colors = CardDefaults.cardColors(containerColor = panel), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Bluetooth, null, tint = mint)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Bluetooth LE", color = Color.White, fontWeight = FontWeight.Bold)
                                Text(connection, color = Color.LightGray, fontSize = 11.sp)
                            }
                            if (scanning) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        }
                        Button(onClick = scan, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Refresh, null); Spacer(Modifier.width(6.dp)); Text(if (scanning) "Scanning…" else "Scan for KS Pro")
                        }
                    }
                }
                Text("NEARBY DEVICES", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
                LazyColumn(Modifier.weight(1f)) {
                    lazyItems(devices) { device ->
                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = panel)) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(device.name ?: "Unknown BLE device", color = Color.White)
                                    Text(device.address, color = Color.Gray, fontSize = 10.sp)
                                }
                                TextButton(onClick = { connect(device) }) { Text("Connect") }
                            }
                        }
                    }
                }
                Text("Watch-face transfer is locked until the KS Pro file format and Bluetooth transfer protocol are verified. No unverified data is written to your watch.", color = Color(0xFFFFC978), fontSize = 11.sp)
            }
            Text("KS Pro · Firmware 1.0.0(14) · Square display", color = Color.Gray, fontSize = 10.sp)
        }
    }
}

@Composable
private fun FacePreview(face: Face, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "face-animation")
    val angle by transition.animateFloat(initialValue = 0f, targetValue = 360f, animationSpec = infiniteRepeatable(tween(6000, easing = LinearEasing)), label = "rotation")
    Canvas(modifier.background(Color(0xFF050812), RoundedCornerShape(18.dp))) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val radius = size.minDimension * 0.39f
        if (face.kind == "Analog" || face.name.contains("Gear")) {
            drawCircle(face.color.copy(alpha = .22f), radius, Offset(cx, cy), style = Stroke(3.dp.toPx()))
            for (i in 0 until 12) {
                val a = Math.PI * i / 6 - Math.PI / 2
                val r1 = radius * .88f; val r2 = radius
                drawLine(face.color, Offset(cx + kotlin.math.cos(a).toFloat()*r1, cy + kotlin.math.sin(a).toFloat()*r1), Offset(cx + kotlin.math.cos(a).toFloat()*r2, cy + kotlin.math.sin(a).toFloat()*r2), 2.dp.toPx(), StrokeCap.Round)
            }
            drawLine(Color.White, Offset(cx, cy), Offset(cx - radius*.28f, cy - radius*.48f), 4.dp.toPx(), StrokeCap.Round)
            drawLine(face.color, Offset(cx, cy), Offset(cx + radius*.68f, cy - radius*.12f), 2.dp.toPx(), StrokeCap.Round)
            drawCircle(face.color, 4.dp.toPx(), Offset(cx, cy))
        } else {
            if (face.animated) {
                rotate(degrees = angle, pivot = Offset(cx, cy)) { drawCircle(face.color.copy(alpha = .8f), radius, Offset(cx, cy), style = Stroke(3.dp.toPx())) }
                drawCircle(face.color.copy(alpha = .2f), radius*.68f, Offset(cx, cy), style = Stroke(2.dp.toPx()))
                drawCircle(face.color, 5.dp.toPx(), Offset(cx + kotlin.math.cos(Math.toRadians(angle.toDouble())).toFloat()*radius*.8f, cy + kotlin.math.sin(Math.toRadians(angle.toDouble())).toFloat()*radius*.8f))
            }
            drawContext.canvas.nativeCanvas.apply {
                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.WHITE; textAlign = android.graphics.Paint.Align.CENTER
                    textSize = size.width * .19f
                    typeface = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL)
                }
                drawText("10:08", cx, cy + size.height*.06f, paint)
                paint.color = face.color.toArgb(); paint.textSize = size.width*.052f
                drawText("MON  ·  24 MAR", cx, cy + size.height*.19f, paint)
                paint.color = android.graphics.Color.LTGRAY; paint.textSize = size.width*.045f
                drawText("♥  82     10000", cx, cy + size.height*.31f, paint)
            }
        }
    }
}
