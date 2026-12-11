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
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat

private val bg=Color(0xFF070A12); private val panel=Color(0xFF121827); private val cyan=Color(0xFF62E6D5)
class MainActivity:ComponentActivity(){
 private var gatt:BluetoothGatt?=null
 private val found=mutableStateListOf<BluetoothDevice>()
 private var status by mutableStateOf("Not connected")
 private var scanning by mutableStateOf(false)
 private val cb=object:ScanCallback(){
  override fun onScanResult(type:Int,result:ScanResult){val d=result.device;if(found.none{it.address==d.address})found.add(d)}
  override fun onScanFailed(code:Int){scanning=false;status="Scan failed: $code"}
 }
 private val perms=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){m->if(m.values.all{it})scan() else status="Bluetooth permission required"}
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);setContent{Screen(status,scanning,found,::askScan,::connect)}}
 private fun askScan(){val p=if(Build.VERSION.SDK_INT>=31) arrayOf(Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT) else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION);val missing=p.filter{ContextCompat.checkSelfPermission(this,it)!=PackageManager.PERMISSION_GRANTED};if(missing.isEmpty())scan() else perms.launch(missing.toTypedArray())}
 @Suppress("MissingPermission") private fun scan(){val a=(getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter;if(a==null||!a.isEnabled){status="Turn on Bluetooth first";return};found.clear();scanning=true;status="Scanning nearby BLE devices…";a.bluetoothLeScanner?.startScan(cb);window.decorView.postDelayed({try{a.bluetoothLeScanner?.stopScan(cb)}catch(_:Exception){};scanning=false;status=if(found.isEmpty())"No BLE devices found" else "Found ${found.size} device(s). Select your watch."},12000)}
 @Suppress("MissingPermission") private fun connect(d:BluetoothDevice){status="Connecting…";gatt?.close();gatt=d.connectGatt(this,false,object:BluetoothGattCallback(){override fun onConnectionStateChange(g:BluetoothGatt,s:Int,n:Int){runOnUiThread{status=if(n==BluetoothProfile.STATE_CONNECTED)"Connected: ${d.name?:d.address}" else "Disconnected ($s)";if(n==BluetoothProfile.STATE_CONNECTED)g.discoverServices()}};override fun onServicesDiscovered(g:BluetoothGatt,s:Int){runOnUiThread{status=if(s==BluetoothGatt.GATT_SUCCESS)"Connected · ${g.services.size} GATT services" else "Service discovery failed"}}},BluetoothDevice.TRANSPORT_LE)}
 override fun onDestroy(){gatt?.close();super.onDestroy()}
}
@Composable private fun Screen(status:String,scanning:Boolean,devices:List<BluetoothDevice>,scan:()->Unit,connect:(BluetoothDevice)->Unit){
 var tab by remember{mutableStateOf("Studio")};var style by remember{mutableStateOf("Digital")};var accent by remember{mutableStateOf(cyan)}
 MaterialTheme(colorScheme=darkColorScheme(primary=cyan,background=bg,surface=panel)){Column(Modifier.fillMaxSize().background(bg).padding(18.dp)){
 Text("KS PRO CONNECT",color=cyan,fontSize=13.sp,fontWeight=FontWeight.Bold,letterSpacing=2.sp);Text("Your watch. Your style.",color=Color.White,fontSize=27.sp,fontWeight=FontWeight.SemiBold)
 Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){listOf("Studio","Connect").forEach{FilterChip(tab==it,{tab=it},{Text(it)})}}
 if(tab=="Studio"){Spacer(Modifier.height(16.dp));Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center){WatchPreview(style,accent,Modifier.fillMaxWidth(.72f).aspectRatio(1f))}
 Text("WATCH FACE STUDIO",color=Color.White,fontWeight=FontWeight.Bold);Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){listOf("Digital","Analog","Neon").forEach{FilterChip(style==it,{style=it},{Text(it)})}}
 Text("Accent color",color=Color.LightGray);Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){listOf(cyan,Color(0xFFFFB547),Color(0xFFFF5C8A),Color(0xFFB58CFF),Color.White).forEach{c->Surface(onClick={accent=c},shape=RoundedCornerShape(50),color=c,modifier=Modifier.size(32.dp).then(if(accent==c)Modifier.border(2.dp,Color.White,RoundedCornerShape(50))else Modifier)){} }}
 Text("Square canvas preview · 1:1 layout",color=Color.Gray,fontSize=12.sp);Spacer(Modifier.weight(1f));Button(onClick={tab="Connect"},modifier=Modifier.fillMaxWidth()){Icon(Icons.Default.Upload,null);Spacer(Modifier.width(8.dp));Text("Connect watch")}}
 else{Card(colors=CardDefaults.cardColors(containerColor=panel)){Column(Modifier.padding(16.dp)){Row(verticalAlignment=Alignment.CenterVertically){Icon(Icons.Default.Bluetooth,null,tint=cyan);Spacer(Modifier.width(8.dp));Column(Modifier.weight(1f)){Text("Bluetooth LE",color=Color.White,fontWeight=FontWeight.Bold);Text(status,color=Color.LightGray,fontSize=12.sp)};if(scanning)CircularProgressIndicator(Modifier.size(22.dp),strokeWidth=2.dp)}
 Button(onClick=scan,modifier=Modifier.fillMaxWidth()){Icon(Icons.Default.Refresh,null);Text(if(scanning)"Scanning…" else "Scan for KS Pro")}}}
 Text("NEARBY DEVICES",color=Color.White,fontWeight=FontWeight.Bold);LazyColumn(Modifier.weight(1f)){items(devices){d->Card(Modifier.fillMaxWidth().padding(vertical=4.dp),colors=CardDefaults.cardColors(containerColor=panel)){Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(d.name?:"Unknown BLE device",color=Color.White);Text(d.address,color=Color.Gray,fontSize=11.sp)};TextButton(onClick={connect(d)}){Text("Connect")}}}}}
 Text("Watch-face upload is disabled until the KS Pro transfer protocol is verified. No unknown data will be written.",color=Color(0xFFFFC978),fontSize=11.sp)
 }
 Text("KS Pro · Firmware 1.0.0(14) · Square display",color=Color.Gray,fontSize=11.sp)
 }}
@Composable private fun WatchPreview(style:String,accent:Color,modifier:Modifier){Canvas(modifier.background(Color(0xFF03050A),RoundedCornerShape(28.dp)).border(1.dp,Color(0xFF283346),RoundedCornerShape(28.dp))){val x=size.width/2;val y=size.height/2
 if(style=="Analog"){drawCircle(accent.copy(alpha=.2f),size.minDimension*.40f,Offset(x,y),style=Stroke(3.dp.toPx()));for(i in 0..11){val a=Math.PI*i/6-Math.PI/2;val r1=size.minDimension*.35f;val r2=size.minDimension*.39f;drawLine(accent,Offset(x+kotlin.math.cos(a).toFloat()*r1,y+kotlin.math.sin(a).toFloat()*r1),Offset(x+kotlin.math.cos(a).toFloat()*r2,y+kotlin.math.sin(a).toFloat()*r2),3.dp.toPx(),StrokeCap.Round)};drawLine(Color.White,Offset(x,y),Offset(x-size.width*.12f,y-size.height*.17f),5.dp.toPx(),StrokeCap.Round);drawLine(accent,Offset(x,y),Offset(x+size.width*.2f,y-size.height*.08f),3.dp.toPx(),StrokeCap.Round);drawCircle(accent,5.dp.toPx(),Offset(x,y))}
 else{drawContext.canvas.nativeCanvas.apply{val p=android.graphics.Paint(3).apply{textAlign=android.graphics.Paint.Align.CENTER;textSize=size.width*.22f;typeface=android.graphics.Typeface.create("sans-serif-light",0);color=android.graphics.Color.WHITE};drawText("10:08",x,y+size.height*.04f,p);p.color=accent.toArgb();p.textSize=size.width*.06f;drawText("MON · 24 MAR",x,y+size.height*.17f,p);p.color=android.graphics.Color.LTGRAY;p.textSize=size.width*.05f;drawText("♥ 152    10000 steps",x,y+size.height*.30f,p)}}}}
