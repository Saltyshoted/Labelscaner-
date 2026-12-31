package com.labelscanner.app

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import java.io.File

@Composable
fun AboutPage(close: () -> Unit) {
    val ctx = LocalContext.current
    val links = LocalUriHandler.current
    val colors = MaterialTheme.colorScheme
    val prefs = remember { ctx.getSharedPreferences("author",0) }
    var path by remember { mutableStateOf(prefs.getString("avatar","").orEmpty()) }
    val scope = rememberCoroutineScope()
    val version = remember { ctx.packageManager.getPackageInfo(ctx.packageName,0).versionName }
    val original = remember {
        runCatching { ctx.assets.open("avatar.jpg").use { BitmapFactory.decodeStream(it) } }.getOrNull()
    }
    fun replace(next:String) {
        val old = path
        prefs.edit().putString("avatar",next).apply()
        path = next
        if(old.isNotEmpty() && next!=old) File(old).delete()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if(uri!=null) scope.launch {
            val saved = withContext(Dispatchers.IO) { runCatching { copyPhoto(ctx,uri) }.getOrNull() }
            if(saved!=null) replace(saved)
            else Toast.makeText(ctx,"Не вдалося відкрити фото",Toast.LENGTH_SHORT).show()
        }
    }
    val avatar = if(path.isEmpty()) original else key(path) { photoBitmap(path,512) } ?: original
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxSize(),color=colors.background) {
            Column(Modifier.statusBarsPadding().navigationBarsPadding().padding(horizontal=18.dp),
                horizontalAlignment=Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().heightIn(min=64.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text("Про програму",Modifier.weight(1f),style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                    IconButton(close) { Icon(Icons.Default.Close,"Закрити") }
                }
                Column(Modifier.widthIn(max=540.dp).verticalScroll(rememberScrollState()).padding(bottom=24.dp),
                    verticalArrangement=Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(colors.primary.copy(alpha=.09f)),
                        contentAlignment=Alignment.Center) {
                        Canvas(Modifier.matchParentSize()) {
                            val d=36.dp.toPx()
                            for(y in 0..(size.height/d).toInt()) for(x in 0..(size.width/d).toInt()) {
                                val left=x*d+(y%2)*d/2
                                for(i in listOf(0,3,5,9)) {
                                    val px=left+i*density
                                    drawLine(colors.primary.copy(alpha=.1f),Offset(px,y*d),Offset(px,y*d+11*density),density)
                                }
                            }
                        }
                        Column(Modifier.padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                            Image(painterResource(R.drawable.scanner),null,Modifier.size(88.dp).clip(RoundedCornerShape(25.dp)))
                            Spacer(Modifier.height(12.dp))
                            Text("Label Scanner",style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            Text("v$version  ·  Android  ·  Release",Modifier.background(colors.surface,CircleShape).padding(horizontal=14.dp,vertical=6.dp),color=colors.primary,style=MaterialTheme.typography.labelMedium)
                        }
                    }
                    Text("Автор",color=colors.primary,style=MaterialTheme.typography.titleSmall)
                    Surface(shape=RoundedCornerShape(24.dp),color=colors.surfaceVariant) {
                        Column(Modifier.padding(16.dp)) {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Box(Modifier.size(76.dp).clip(CircleShape).background(colors.primary)
                                    .clickable(onClickLabel="Вибрати аватарку") { picker.launch("image/*") },contentAlignment=Alignment.Center) {
                                    if(avatar!=null) Image(avatar.asImageBitmap(),"Аватарка asphyxia",Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                                    else Text("a",color=colors.onPrimary,style=MaterialTheme.typography.displayMedium)
                                }
                                Spacer(Modifier.width(16.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("asphyxia",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                                    Text("Автор Label Scanner",style=MaterialTheme.typography.bodyMedium)
                                }
                                IconButton({picker.launch("image/*")}) { Icon(Icons.Default.AddAPhoto,"Змінити аватарку на цьому пристрої") }
                            }
                            if(path.isNotEmpty()) TextButton({replace("")}) { Text("Відновити аватарку") }
                            Spacer(Modifier.height(14.dp))
                            Button(onClick={
                                runCatching { links.openUri("https://t.me/asphyx404") }.onFailure {
                                    Toast.makeText(ctx,"Відкрийте @asphyx404 у Telegram",Toast.LENGTH_LONG).show()
                                }
                            },modifier=Modifier.fillMaxWidth().heightIn(min=52.dp)) {
                                Icon(Icons.Default.Send,null)
                                Spacer(Modifier.width(10.dp))
                                Text("Telegram · @asphyx404")
                            }
                        }
                    }
                    Row(Modifier.padding(8.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Default.Shield,null,tint=colors.primary)
                        Text("Створено для особистого використання. Платне розповсюдження заборонено.",style=MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
