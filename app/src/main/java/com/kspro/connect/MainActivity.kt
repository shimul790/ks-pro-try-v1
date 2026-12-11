package com.kspro.connect

import android.Manifest
import android.bluetooth.*
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.le.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import java.util.UUID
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
    private val mainHandler = Handler(Looper.getMainLooper())
    private var scanTimeout: Runnable? = null
    private var protocolLog by mutableStateOf(listOf<String>())
    private var faceProbeStatus by mutableStateOf("Select a photo and connect to the watch to check compatibility.")
    private var pendingFaceProbe by mutableStateOf(false)
    private var pendingFaceCrc: Int = 0
    private var gattSummary by mutableStateOf("Not collected yet")
    private var deviceSummary by mutableStateOf("No device selected")
    private var mtuSummary by mutableStateOf("Default MTU")
    private var rssiSummary by mutableStateOf("Not measured")
    private var batterySummary by mutableStateOf("Not received")
    private var otaAddressSummary by mutableStateOf("Not queried")
    private var latestOtaAddress: ByteArray? = null
    private val otaAddressAccumulator = KsProProtocol.FrameAccumulator()
    private val readableQueue = mutableListOf<BluetoothGattCharacteristic>()
    private var readableIndex = 0
    private val diagnosticFile by lazy { java.io.File(filesDir, "kspro-diagnostics.log") }
    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(type: Int, result: ScanResult) {
            val d = result.device
            val adv = result.scanRecord?.bytes?.let { KsProProtocol.hex(it) } ?: "none"
            val name = runCatching { d.name }.getOrNull() ?: result.scanRecord?.deviceName ?: "Unknown"
            val advertisesKsProService = result.scanRecord?.serviceUuids?.any { it.uuid == KsProProtocol.SERVICE_UUID } == true
            val isKsPro = name.contains("ks pro", ignoreCase = true) || advertisesKsProService
            if (!isKsPro) {
                addLog("SCAN IGNORED · non-KS-Pro device name=$name · RSSI=${result.rssi} dBm · adv=$adv")
                return
            }
            if (devices.none { it.address == d.address }) {
                devices.add(d)
                addLog("KS PRO CANDIDATE · name=$name · RSSI=${result.rssi} dBm · bond=${d.bondState} · service6006=$advertisesKsProService · adv=$adv")
            }
        }
        override fun onScanFailed(code: Int) {
            scanning = false
            connection = "Scan failed: $code"
            addLog("BLE scan failed · code=$code")
        }
    }
    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it.values.all { granted -> granted }) startScan() else connection = "Bluetooth permission required"
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installCrashCapture()
        addLog("App started · Android " + Build.VERSION.RELEASE + " · " + Build.MANUFACTURER + " " + Build.MODEL)
        setContent { AppScreen(connection, scanning, devices, protocolLog, ::requestScan, ::connectWatch, ::shareDiagnostics, ::checkPhotoFace, faceProbeStatus, ::requestOtaAddress, otaAddressSummary) }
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
        scanTimeout?.let { mainHandler.removeCallbacks(it) }
        try { adapter.bluetoothLeScanner?.stopScan(scanCallback) } catch (_: Exception) {}
        devices.clear(); scanning = true; connection = "Scanning for nearby BLE devices…"
        adapter.bluetoothLeScanner?.startScan(scanCallback)
        scanTimeout = Runnable {
            if (scanning) {
                try { adapter.bluetoothLeScanner?.stopScan(scanCallback) } catch (_: Exception) {}
                scanning = false
                if (!connection.startsWith("Connected")) {
                    connection = if (devices.isEmpty()) "No KS Pro watch found. Keep watch awake and nearby." else "Found ${devices.size} KS Pro candidate(s) · tap CONNECT"
                }
            }
        }
        mainHandler.postDelayed(scanTimeout!!, 12000)
    }
    @Suppress("MissingPermission")
    private fun connectWatch(device: BluetoothDevice) {
        scanTimeout?.let { mainHandler.removeCallbacks(it) }
        scanTimeout = null
        try {
            val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
            adapter.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: Exception) {}
        scanning = false
        connection = "Connecting to ${device.name ?: "KS Pro"}…"
        gatt?.close()
        deviceSummary = "Name=${device.name ?: "Unknown"} · Bond=${device.bondState} · Type=${device.type}"
        addLog("CONNECT TARGET · ${deviceSummary}")
        gatt = device.connectGatt(this, false, object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                addLog("GATT CONNECTION STATE · status=$status · state=$newState · device=${device.name ?: device.address}")
                runOnUiThread {
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        connection = "GATT connection failed · status=$status"
                        addLog("GATT CONNECTION ERROR · status=$status")
                        if (gatt === g) gatt = null
                        g.close()
                    } else if (newState == BluetoothProfile.STATE_CONNECTED) {
                        gatt = g
                        connection = "Connected: ${device.name ?: device.address} · discovering services…"
                        val queued = g.discoverServices()
                        addLog(if (queued) "GATT service discovery queued" else "GATT service discovery could not be queued")
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        connection = "Disconnected"
                        gattSummary = "Disconnected"
                        otaAddressSummary = "Not connected"
                        latestOtaAddress = null
                        if (gatt === g) gatt = null
                        g.close()
                        addLog("GATT DISCONNECTED · status=$status")
                    } else {
                        connection = "GATT state=$newState"
                    }
                }
            }
            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    runOnUiThread { connection = "Connected; service discovery failed ($status)" }
                    return
                }
                val service = g.getService(KsProProtocol.SERVICE_UUID)
                runOnUiThread {
                    connection = if (service != null) "KS Pro protocol service found · enabling notifications" else "Connected · ${g.services.size} services; KS Pro service not found"
                    addLog("GATT services discovered: ${g.services.size}")
                    gattSummary = "Services=${g.services.size}"
                    g.services.forEach { discovered ->
                        addLog("SERVICE ${discovered.uuid}")
                        discovered.characteristics.forEach { ch ->
                            val props = buildList {
                                if (ch.properties and BluetoothGattCharacteristic.PROPERTY_READ != 0) add("READ")
                                if (ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) add("WRITE")
                                if (ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) add("WRITE_NO_RESPONSE")
                                if (ch.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) add("NOTIFY")
                                if (ch.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0) add("INDICATE")
                            }.joinToString(",")
                            addLog("CHAR ${ch.uuid} [${props.ifEmpty { "no-properties" }}]")
                            ch.descriptors.forEach { descriptor -> addLog("DESC ${ch.uuid} -> ${descriptor.uuid}") }
                        }
                    }
                    val ota = g.getService(KsProProtocol.OTA_SERVICE_UUID)
                    addLog(if (ota == null) "OTA service 0x1530 not exposed in normal mode" else "OTA service 0x1530 PRESENT")
                    if (service == null) addLog("Missing service 0x6006")
                }
                if (service != null) enableNotification(g, service, KsProProtocol.RESPONSE)
                try { g.requestMtu(247) } catch (e: Exception) { addLog("MTU request error · ${e.message}") }
            }

            @Suppress("MissingPermission", "DEPRECATION")
            override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    addLog("Notification setup failed: ${descriptor.characteristic.uuid} ($status)")
                    return
                }
                when (descriptor.characteristic.uuid) {
                    KsProProtocol.RESPONSE -> {
                        addLog("0x8002 notifications enabled")
                        g.getService(KsProProtocol.SERVICE_UUID)?.let { enableNotification(g, it, KsProProtocol.WATCH_PUSH) }
                    }
                    KsProProtocol.WATCH_PUSH -> {
                        addLog("0x8004 notifications enabled")
                        runOnUiThread { connection = "Connected · KS Pro protocol ready" }
                        sendBatteryQuery(g)
                        try { g.readRemoteRssi() } catch (e: Exception) { addLog("RSSI request error · ${e.message}") }
                        readableQueue.clear()
                        g.services.forEach { svc -> svc.characteristics.forEach { ch -> if (ch.properties and BluetoothGattCharacteristic.PROPERTY_READ != 0) readableQueue.add(ch) } }
                        readableIndex = 0
                        mainHandler.postDelayed({ readNextCharacteristic(g) }, 350)
                    }
                }
            }

            @Suppress("DEPRECATION")
            override fun onCharacteristicRead(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS) characteristic.value?.let { addLog("READ ${characteristic.uuid} = ${KsProProtocol.hex(it)}") }
                else addLog("READ FAILED ${characteristic.uuid} · status=$status")
                mainHandler.postDelayed({ readNextCharacteristic(g) }, 160)
            }

            override fun onCharacteristicRead(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS) addLog("READ ${characteristic.uuid} = ${KsProProtocol.hex(value)}")
                else addLog("READ FAILED ${characteristic.uuid} · status=$status")
                mainHandler.postDelayed({ readNextCharacteristic(g) }, 160)
            }

            override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
                runOnUiThread { mtuSummary = if (status == BluetoothGatt.GATT_SUCCESS) "Negotiated MTU=$mtu" else "MTU request failed · status=$status" }
                addLog("MTU RESULT · mtu=$mtu · status=$status")
            }

            override fun onReadRemoteRssi(g: BluetoothGatt, rssi: Int, status: Int) {
                val resultText = if (status == BluetoothGatt.GATT_SUCCESS) "$rssi dBm" else "RSSI read failed · status=$status"
                runOnUiThread { rssiSummary = resultText }
                addLog("RSSI RESULT · $resultText")
            }

            @Suppress("DEPRECATION")
            override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
                characteristic.value?.let { handleProtocolPacket(characteristic.uuid, it) }
            }

            override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
                handleProtocolPacket(characteristic.uuid, value)
            }
        }, BluetoothDevice.TRANSPORT_LE)
    }

    @Suppress("MissingPermission", "DEPRECATION")
    private fun enableNotification(g: BluetoothGatt, service: BluetoothGattService, uuid: UUID) {
        val ch = service.getCharacteristic(uuid)
        if (ch == null) { addLog("Missing characteristic $uuid"); return }
        val cccd = ch.getDescriptor(UUID.fromString("00002902-0000-1000-8000-00805f9b34fb"))
        if (cccd == null) { addLog("Missing CCCD for $uuid"); return }
        g.setCharacteristicNotification(ch, true)
        cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        if (!g.writeDescriptor(cccd)) addLog("Could not queue notification setup for $uuid")
    }

    @Suppress("MissingPermission", "DEPRECATION")
    private fun sendBatteryQuery(g: BluetoothGatt) {
        val service = g.getService(KsProProtocol.SERVICE_UUID) ?: return
        val command = service.getCharacteristic(KsProProtocol.COMMAND) ?: return
        val response = service.getCharacteristic(KsProProtocol.RESPONSE) ?: return
        command.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        command.value = KsProProtocol.frame(0x08, 0x70, byteArrayOf(0x00))
        val queued = g.writeCharacteristic(command)
        if (queued) {
            addLog("TX 0x8001 ${KsProProtocol.hex(command.value)}")
            // Android's GATT stack serializes writes; give the no-response command
            // time to leave the queue before sending the protocol ACK kick.
            mainHandler.postDelayed({
                if (gatt === g) {
                    response.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                    response.value = byteArrayOf(0x03)
                    val ackQueued = g.writeCharacteristic(response)
                    addLog(if (ackQueued) "TX 0x8002 03 · ACK kick queued" else "ACK kick could not be queued")
                }
            }, 120)
            addLog("Safe battery query queued")
        } else addLog("Battery query could not be queued")
    }

    private fun checkPhotoFace(source: android.graphics.Bitmap) {
        try {
            val address = latestOtaAddress
            val encoded = if (address != null) WatchFaceImageEncoder.buildPackage(source, address, 1)
                else WatchFaceImageEncoder.buildImagePayload(source, 1)
            val output = java.io.File(filesDir, if (address != null) "kspro-watchface-id1.uface" else "kspro-410x502-preview.uface-payload")
            output.writeBytes(encoded.imagePayload)
            if (address != null) {
                val settings = KsProOtaProtocol.settingsPacket(KsProOtaProtocol.IMAGE_TYPE_PICTURE, encoded.imagePayload)
                val upload = KsProOtaProtocol.uploadCommand(KsProOtaProtocol.dataPayload(encoded.imagePayload).size.toLong())
                val chunks = KsProOtaProtocol.chunks(encoded.imagePayload)
                faceProbeStatus = "UFACE package + OTA plan prepared · ${encoded.imagePayload.size} bytes · ${chunks.size} chunks · CRC16=${"%04X".format(encoded.mainCrc16)}. Saved locally; not transmitted."
                addLog("OTA PLAN READY · address=${KsProProtocol.hex(address)} · enter=${KsProProtocol.hex(KsProOtaProtocol.enterOta(address))}")
                addLog("OTA SETTINGS · ${KsProProtocol.hex(settings)}")
                addLog("OTA UPLOAD · ${KsProProtocol.hex(upload)} · chunks=${chunks.size} · chunkSize=2048")
                addLog("OTA FINAL COMMANDS · CRC_CHECK=${KsProProtocol.hex(KsProOtaProtocol.crcCheckCommand())} · END=${KsProProtocol.hex(KsProOtaProtocol.endCommand())}")
            } else {
                faceProbeStatus = "UFACE image payload prepared: 410×502 main + 410×502 thumbnail · ${encoded.imagePayload.size} bytes · CRC16=${"%04X".format(encoded.mainCrc16)}. Read OTA address first to create full package. Saved locally; not sent."
            }
            addLog("UFACE ENCODE OK · size=${encoded.imagePayload.size} · mainCRC16=${"%04X".format(encoded.mainCrc16)} · dither=not available in extracted Smali constants")
            addLog("DIMENSION HEADER · ${KsProProtocol.hex(WatchFaceImageEncoder.dimensionHeader(410, 502))}")
        } catch (e: Exception) {
            faceProbeStatus = "UFACE encode failed: ${e.message ?: e.javaClass.simpleName}"
            addLog("UFACE ENCODE ERROR · ${android.util.Log.getStackTraceString(e)}")
        }
    }

    @Suppress("MissingPermission", "DEPRECATION")
    private fun requestOtaAddress() {
        val currentGatt = gatt
        if (currentGatt == null) {
            otaAddressSummary = "Connect to KS Pro first."
            addLog("GET OTA ADDRESS BLOCKED · no active GATT connection")
            return
        }
        val service = currentGatt.getService(KsProProtocol.SERVICE_UUID)
        val command = service?.getCharacteristic(KsProProtocol.COMMAND)
        if (command == null) {
            otaAddressSummary = "KS Pro command characteristic 0x8001 is unavailable."
            addLog("GET OTA ADDRESS BLOCKED · missing 0x6006/0x8001")
            return
        }
        val request = KsProProtocol.getOtaAddressRequest(1L)
        otaAddressAccumulator.clear()
        command.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        command.value = request
        val queued = currentGatt.writeCharacteristic(command)
        otaAddressSummary = if (queued) "GetOtaAddress request sent for watchface ID 1; waiting for response." else "Could not queue GetOtaAddress request."
        addLog((if (queued) "TX GET_OTA_ADDRESS · " else "GET_OTA_ADDRESS QUEUE FAILED · ") + KsProProtocol.hex(request))
    }

    @Suppress("MissingPermission")
    private fun readNextCharacteristic(g: BluetoothGatt) {
        if (gatt !== g || readableIndex >= readableQueue.size) {
            if (readableQueue.isNotEmpty()) addLog("READ SWEEP COMPLETE · ${readableIndex}/${readableQueue.size} readable characteristics")
            return
        }
        val ch = readableQueue[readableIndex++]
        try {
            if (!g.readCharacteristic(ch)) {
                addLog("READ NOT QUEUED ${ch.uuid}")
                mainHandler.postDelayed({ readNextCharacteristic(g) }, 160)
            }
        } catch (e: Exception) {
            addLog("READ ERROR ${ch.uuid} · ${e.message}")
            mainHandler.postDelayed({ readNextCharacteristic(g) }, 160)
        }
    }

    private fun handleProtocolPacket(uuid: UUID, bytes: ByteArray) {
        val label = if (uuid == KsProProtocol.RESPONSE) "0x8002" else "0x8004"
        addLog("$label NOTIFY · len=${bytes.size} · ${KsProProtocol.hex(bytes)}")
        if (uuid == KsProProtocol.RESPONSE) {
            otaAddressAccumulator.append(bytes).forEach { frame ->
                if (frame.size > 1 && (frame[1].toInt() and 0xFF) == 0x1E) {
                    val parsed = KsProProtocol.parseOtaAddressResponse(frame)
                    if (parsed == null) {
                        runOnUiThread { otaAddressSummary = "Malformed GetOtaAddress response: ${KsProProtocol.hex(frame)}" }
                        addLog("GET_OTA_ADDRESS PARSE FAILED · ${KsProProtocol.hex(frame)}")
                    } else {
                        latestOtaAddress = parsed.address?.copyOfRange(0, 4)
                        val addressText = latestOtaAddress?.let { KsProProtocol.hex(it) } ?: "FF FF FF FF / no address"
                        runOnUiThread { otaAddressSummary = "Response status=0x%02X · address=%s".format(parsed.statusByte, addressText) }
                        addLog("GET_OTA_ADDRESS RESPONSE · status=0x%02X · address=%s".format(parsed.statusByte, addressText))
                    }
                }
            }
        }
        if (uuid == KsProProtocol.RESPONSE && bytes.size == 7 &&
            (bytes[0].toInt() and 0xFF) == 0x6F &&
            (bytes[1].toInt() and 0xFF) == 0x08 &&
            (bytes[2].toInt() and 0xFF) == 0x80 &&
            (bytes[3].toInt() and 0xFF) == 0x01 &&
            (bytes[4].toInt() and 0xFF) == 0x00 &&
            (bytes[6].toInt() and 0xFF) == 0x8F) {
            val percent = bytes[5].toInt() and 0xFF
            val parsed = if (percent <= 100) "$percent%" else "Out-of-range value $percent"
            runOnUiThread { batterySummary = parsed }
            addLog("BATTERY PARSED · $parsed")
        }
        if (uuid == KsProProtocol.RESPONSE && pendingFaceProbe && bytes.size >= 11 &&
            (bytes[0].toInt() and 0xFF) == 0x6F &&
            (bytes[1].toInt() and 0xFF) == 0x20 &&
            (bytes[2].toInt() and 0xFF) == 0x80) {
            val length = (bytes[3].toInt() and 0xFF) or ((bytes[4].toInt() and 0xFF) shl 8)
            if (length == 5 && bytes.size >= 11) {
                // The Appscomm response encodes the first byte as a signed Java byte,
                // then masks it to 12 bits. Preserve that exact decoding.
                val slotToken = bytes[5].toInt() and 0x0FFF
                val address = (bytes[6].toLong() and 0xFF) or
                    ((bytes[7].toLong() and 0xFF) shl 8) or
                    ((bytes[8].toLong() and 0xFF) shl 16) or
                    ((bytes[9].toLong() and 0xFF) shl 24)
                faceProbeStatus = if (slotToken == 0) {
                    "Watch reports this photo is already installed (OTA address 0x%08X).".format(address)
                } else {
                    "Watch answered the photo check · token $slotToken · OTA address 0x%08X. Transfer compatibility is promising, not yet proven.".format(address)
                }
                pendingFaceProbe = false
                addLog("WATCHFACE CHECK RESULT · token=$slotToken · address=0x%08X".format(address))
            }
        } else if (uuid == KsProProtocol.RESPONSE && pendingFaceProbe && bytes.size >= 8 &&
            (bytes[0].toInt() and 0xFF) == 0x6F &&
            (bytes[1].toInt() and 0xFF) == 0x01 &&
            (bytes[2].toInt() and 0xFF) == 0x81 &&
            (bytes[5].toInt() and 0xFF) == 0x20) {
            val status = bytes[6].toInt() and 0xFF
            faceProbeStatus = "Watch acknowledged the request (status $status), but did not return an OTA address."
            pendingFaceProbe = false
        }
    }

    private fun addLog(line: String) {
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        val entry = stamp + " | " + line
        try {
            diagnosticFile.appendText(entry + "\n")
            val lines = diagnosticFile.readLines()
            if (lines.size > 250) diagnosticFile.writeText(lines.takeLast(250).joinToString("\n", postfix = "\n"))
        } catch (_: Exception) {}
        runOnUiThread { protocolLog = (protocolLog + entry).takeLast(20) }
    }

    private fun installCrashCapture() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try { diagnosticFile.appendText("\n=== FATAL CRASH ===\n" + thread.name + "\n" + android.util.Log.getStackTraceString(error) + "\n") } catch (_: Exception) {}
            previous?.uncaughtException(thread, error)
        }
    }

    private fun shareDiagnostics() {
        val report = buildString {
            appendLine("KS Pro Connect Diagnostic Report")
            appendLine("App: " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")")
            appendLine("Android: " + Build.VERSION.RELEASE + " / SDK " + Build.VERSION.SDK_INT)
            appendLine("Phone: " + Build.MANUFACTURER + " " + Build.MODEL)
            appendLine("Connection: " + connection)
            appendLine("Device: " + deviceSummary)
            appendLine("GATT: " + gattSummary)
            appendLine("MTU: " + mtuSummary)
            appendLine("RSSI: " + rssiSummary)
            appendLine("Battery: " + batterySummary)
            appendLine("GetOtaAddress: " + otaAddressSummary)
            appendLine("Last OTA address bytes: " + (latestOtaAddress?.let { KsProProtocol.hex(it) } ?: "not available"))
            appendLine("Watch-face dimensions: main=410x502, thumbnail=410x502")
            appendLine("UFACE dithering matrix recovered: " + WatchFaceImageEncoder.DITHER_MATRIX_VERIFIED)
            appendLine("UFACE dimension header test: " + KsProProtocol.hex(WatchFaceImageEncoder.dimensionHeader(410, 502)))
            appendLine("OTA packet builders: enter/settings/upload/chunks/CRC-check/end available; live OTA write intentionally not enabled until ACK behavior is verified")
            appendLine("Protocol self-tests:")
            appendLine(KsProProtocolSelfTest.run().joinToString("\n"))
            appendLine("Bluetooth enabled: " + runCatching { (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter?.isEnabled }.getOrNull())
            appendLine("Permissions: " + (if (Build.VERSION.SDK_INT >= 31) "SCAN=" + (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED) + ", CONNECT=" + (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) else "LOCATION=" + (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED)))
            appendLine("Recent BLE events:")
            appendLine(protocolLog.joinToString("\n"))
            appendLine("Saved log and crash trace:")
            if (diagnosticFile.exists()) appendLine(diagnosticFile.readText()) else appendLine("No saved log")
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "KS Pro Connect diagnostic report")
            putExtra(Intent.EXTRA_TEXT, report.take(90000))
        }
        startActivity(Intent.createChooser(intent, "Share diagnostic report"))
    }

    override fun onDestroy() { scanTimeout?.let { mainHandler.removeCallbacks(it) }; gatt?.close(); super.onDestroy() }
}

@Composable
private fun AppScreen(connection: String, scanning: Boolean, devices: List<BluetoothDevice>, protocolLog: List<String>, scan: () -> Unit, connect: (BluetoothDevice) -> Unit, shareDiagnostics: () -> Unit, checkPhotoFace: (android.graphics.Bitmap) -> Unit, faceProbeStatus: String, requestOtaAddress: () -> Unit, otaAddressSummary: String) {
    var page by remember { mutableStateOf("Studio") }
    var selected by remember { mutableIntStateOf(0) }
    var filter by remember { mutableStateOf("All") }
    val face = faces[selected]
    MaterialTheme(colorScheme = darkColorScheme(primary = mint, background = bg, surface = panel)) {
        Column(Modifier.fillMaxSize().background(bg).padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text("KS PRO CONNECT", color = mint, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Text("Your watch. Your style.", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            Button(
                onClick = { page = "Connect" },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = mint, contentColor = bg)
            ) {
                Icon(Icons.Default.Bluetooth, null)
                Spacer(Modifier.width(8.dp))
                Text("CONNECT YOUR KS PRO WATCH", fontWeight = FontWeight.Bold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Studio", "Photo Face", "Connect").forEach { tab -> FilterChip(selected = page == tab, onClick = { page = tab }, label = { Text(tab) }) }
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
            } else if (page == "Photo Face") {
                PhotoFaceStudio(onCheck = checkPhotoFace, transferStatus = faceProbeStatus, shareDiagnostics = shareDiagnostics)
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
                        OutlinedButton(onClick = requestOtaAddress, modifier = Modifier.fillMaxWidth()) {
                            Text("Read watch-face OTA address (ID 1)")
                        }
                        Text(otaAddressSummary, color = Color(0xFF9CE9DE), fontSize = 11.sp)
                    }
                }
                Text("NEARBY DEVICES", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
                LazyColumn(Modifier.weight(1f)) {
                    lazyItems(devices) { device ->
                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { connect(device) }, colors = CardDefaults.cardColors(containerColor = panel)) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(device.name ?: "Unknown BLE device", color = Color.White)
                                    Text(device.address, color = Color.Gray, fontSize = 10.sp)
                                }
                                Button(
                                    onClick = { connect(device) },
                                    colors = ButtonDefaults.buttonColors(containerColor = mint, contentColor = bg),
                                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)
                                ) { Text("CONNECT", fontWeight = FontWeight.Bold) }
                            }
                        }
                    }
                }
                Text("Image encoding and verified packet builders are available. Full OTA transmission remains protected until real watch acknowledgements and retry behavior are confirmed.", color = Color(0xFFFFC978), fontSize = 11.sp)
                Button(onClick = shareDiagnostics, modifier = Modifier.fillMaxWidth()) { Text("Share diagnostic report") }
                if (protocolLog.isNotEmpty()) {
                    Text("LIVE BLE DIAGNOSTICS", color = mint, fontWeight = FontWeight.Bold, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                    Card(colors = CardDefaults.cardColors(containerColor = panel), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp)) {
                            protocolLog.takeLast(6).forEach { Text(it, color = Color.LightGray, fontSize = 10.sp) }
                        }
                    }
                }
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
