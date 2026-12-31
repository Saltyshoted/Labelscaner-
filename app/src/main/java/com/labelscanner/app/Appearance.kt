package com.labelscanner.app

import android.graphics.Bitmap
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.sin

@Composable
fun accentForStatus(c: Color) =
    if (MaterialTheme.colorScheme.surface.luminance() < .4f) lerp(c,Color.White,.46f) else c

// Two separable box passes on a bounded copy, independent of Android API level.
fun soften(source: Bitmap, radius: Int): Bitmap {
    if (radius == 0) return source
    val scale = minOf(1f, 720f / maxOf(source.width,source.height))
    val w = (source.width*scale).toInt().coerceAtLeast(1)
    val h = (source.height*scale).toInt().coerceAtLeast(1)
    val a = IntArray(w*h)
    val b = IntArray(w*h)
    Bitmap.createScaledBitmap(source,w,h,true).getPixels(a,0,w,0,0,w,h)
    fun pass(src:IntArray, dst:IntArray, width:Int, height:Int) {
        val n = radius*2+1
        for (y in 0 until height) {
            var r=0
            var g=0
            var blue=0
            fun add(x:Int, sign:Int) {
                val p=src[y*width+x.coerceIn(0,width-1)]
                r+=((p ushr 16) and 255)*sign
                g+=((p ushr 8) and 255)*sign
                blue+=(p and 255)*sign
            }
            for (x in -radius..radius) add(x,1)
            for (x in 0 until width) {
                dst[x*height+y] = (255 shl 24) or ((r/n) shl 16) or ((g/n) shl 8) or (blue/n)
                add(x-radius,-1)
                add(x+radius+1,1)
            }
        }
    }
    repeat(2) { pass(a,b,w,h); pass(b,a,h,w) }
    return Bitmap.createBitmap(a,w,h,Bitmap.Config.ARGB_8888)
}

@Composable
fun Snow(count:Int, accent:Color) {
    val seconds = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start=withFrameNanos { it }
        while (isActive) {
            withFrameNanos { seconds.floatValue=(it-start)/1e9f }
            delay(24)
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val t=seconds.floatValue
        repeat(count) { i ->
            val depth = (i*37%101)/100f
            val x = ((i*.618034f + .024f*sin(t*.8f+i)+1f)%1f)*size.width
            val y = ((i*.38197f+t*(.045f+.075f*depth))%1f)*size.height
            val radius=(1f+depth*2.1f)*density
            drawCircle(accent.copy(alpha=.19f),radius*1.5f,Offset(x,y))
            drawCircle(Color.White.copy(alpha=.45f+.45f*depth),radius,Offset(x,y))
        }
    }
}

@Composable
fun Appearance() {
    val ctx=LocalContext.current
    val prefs=remember { ctx.getSharedPreferences("appearance",0) }
    var mode by remember { mutableIntStateOf(prefs.getInt("mode",0)) }
    var palette by remember { mutableIntStateOf(prefs.getInt("palette",0)) }
    var path by remember { mutableStateOf(prefs.getString("wall","").orEmpty()) }
    var blur by remember { mutableIntStateOf(prefs.getInt("blur",5)) }
    var snow by remember { mutableIntStateOf(prefs.getInt("snow",0)) }
    var dialog by rememberSaveable { mutableStateOf(false) }
    var about by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(mode,palette,path,blur,snow) {
        prefs.edit().putInt("mode",mode).putInt("palette",palette).putString("wall",path)
            .putInt("blur",blur).putInt("snow",snow).apply()
    }
    val dark=mode==2 || (mode==0 && isSystemInDarkTheme())
    val colors=listOf(Color(0xFF00695F),Color(0xFF5650AF),Color(0xFF145FA0),Color(0xFFA63862))
    val accent=colors[palette.coerceAtLeast(0)]
    val base=if(dark) darkColorScheme() else lightColorScheme()
    val scheme=if(palette<0 && Build.VERSION.SDK_INT>=31) {
        if(dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    } else base.copy(primary=if(dark) lerp(accent,Color.White,.58f) else accent,
        onPrimary=if(dark) Color.Black else Color.White,
        surface=lerp(base.surface,accent,.045f),background=lerp(base.background,accent,.08f),
        surfaceVariant=lerp(base.surface,accent,.16f))
    val src=if(path.isEmpty()) null else key(path) { photoBitmap(path,2048) }
    val wall by produceState<Bitmap?>(null,src,blur) {
        if(src==null) value=null else {
            delay(90)
            value=withContext(Dispatchers.Default) { soften(src,blur) }
        }
    }
    val scope=rememberCoroutineScope()
    fun replace(next:String) {
        val old=path
        path=next
        prefs.edit().putString("wall",next).apply()
        if(old.isNotEmpty() && old!=next) File(old).delete()
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if(uri!=null) scope.launch {
            val file=withContext(Dispatchers.IO) { runCatching { copyPhoto(ctx,uri) }.getOrNull() }
            if(file!=null) replace(file) else Toast.makeText(ctx,"Не вдалося відкрити зображення",Toast.LENGTH_SHORT).show()
        }
    }
    val activity = androidx.compose.ui.platform.LocalView.current.context as? android.app.Activity
    SideEffect {
        activity?.window?.let { w ->
            w.statusBarColor = android.graphics.Color.TRANSPARENT
            w.navigationBarColor = if (Build.VERSION.SDK_INT >= 26) android.graphics.Color.TRANSPARENT else android.graphics.Color.BLACK
            if (Build.VERSION.SDK_INT >= 29) w.isNavigationBarContrastEnforced = false
            androidx.core.view.WindowCompat.getInsetsController(w, w.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(colorScheme=scheme) {
        Box(Modifier.fillMaxSize().background(scheme.surface).windowInsetsPadding(WindowInsets.safeDrawing).clipToBounds().background(scheme.background)) {
            wall?.let {
                Image(it.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(scheme.background.copy(alpha=.47f)))
            }
            LabelScannerApp({about=true},{dialog=true},if(dialog || about) 0 else snow,scheme.primary)
        }
        if(about) AboutPage { about=false } else if(dialog) AlertDialog(
            onDismissRequest={dialog=false},
            title={Row(verticalAlignment=Alignment.CenterVertically) { Text("Оформлення",Modifier.weight(1f)); IconButton({about=true}) { Icon(Icons.Default.Info,"Про програму", tint=scheme.primary) } }},
            text={
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth().height(108.dp).clip(RoundedCornerShape(22.dp)).background(scheme.primary)) {
                        wall?.let { Image(it.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop) }
                        if(snow>0) Snow(snow,scheme.primary)
                        Text("Label Scanner",Modifier.align(Alignment.Center).background(scheme.surface.copy(alpha=.88f),CircleShape).padding(12.dp),color=scheme.onSurface)
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                        listOf("Система","Світла","Темна").forEachIndexed { i,label ->
                            FilterChip(mode==i,{mode=i},{Text(label)})
                        }
                    }
                    Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        colors.forEachIndexed { i,c ->
                            Box(Modifier.size(42.dp).background(c,CircleShape).clickable(onClickLabel="Колір ${i+1}") {palette=i},contentAlignment=Alignment.Center) {
                                if(palette==i) Icon(Icons.Default.Check,"Обрано",tint=Color.White)
                            }
                        }
                    }
                    if(Build.VERSION.SDK_INT>=31) Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("Кольори Material You",Modifier.weight(1f))
                        Switch(palette<0,{palette=if(it) -1 else 0})
                    }
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        FilledTonalButton({picker.launch("image/*")}) { Text("Шпалери") }
                        if(path.isNotEmpty()) TextButton({replace("")}) { Text("Прибрати") }
                    }
                    if(path.isNotEmpty()) {
                        Text("Розмиття · ${blur*4}%")
                        Slider(blur.toFloat(),{blur=it.toInt()},valueRange=0f..25f)
                    }
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("Сніг",Modifier.weight(1f))
                        Switch(snow>0,{snow=if(it) 42 else 0})
                    }
                    if(snow>0) {
                        Text("Кількість частинок · $snow")
                        Slider(snow.toFloat(),{snow=it.toInt()},valueRange=8f..100f)
                    }
                }
            },
            dismissButton={TextButton({mode=0;palette=0;blur=5;snow=0;replace("")}) {Text("Скинути")}},
            confirmButton={Button({dialog=false}) {Text("Готово")}}
        )
    }
}
