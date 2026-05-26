package com.huinyagsi.sideloader

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.StatFs
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// 1. Единый глобальный стейт процесса установки
object SideloadState {
    var isInstalling by mutableStateOf(false)
    var currentStageText by mutableStateOf("")
    var currentProgress by mutableStateOf(0)
    var shouldFinish by mutableStateOf(false)
}

// 2. ОТДЕЛЬНЫЙ класс фоновой службы (не пихай его внутрь MainActivity!)
class SideloadService : Service() {
    private val serviceScope = CoroutineScope(Dispatchers.Default + Job())
    private val channelId = "gsi_sideload_channel"
    private lateinit var notificationManager: NotificationManager
    private var isRunning = false

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Flashing Progress", NotificationManager.IMPORTANCE_LOW)
            notificationManager.createNotificationChannel(channel)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!isRunning) {
            runFakeInstallation()
        }
        return START_STICKY
    }

    private fun runFakeInstallation() {
        isRunning = true
        SideloadState.isInstalling = true
        SideloadState.shouldFinish = false

        val initialNotification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("HuinyaGSI Sideloader")
            .setContentText("Starting installation...")
            .setProgress(100, 0, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(4004, initialNotification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(4004, initialNotification)
        }

        serviceScope.launch {
            val stages = listOf(
                "Preparing image file..." to 60000L,
                "Creating userdata partition..." to 5000L,
                "Processing userdata partition…" to 10000L,
                "Creating system partition…" to 5000L,
                "Processing system partition…" to 30000L
            )

            for (stage in stages) {
                val stageText = stage.first
                val duration = stage.second
                SideloadState.currentStageText = stageText

                val startTime = System.currentTimeMillis()
                var lastNotificationUpdateTime = 0L

                while (System.currentTimeMillis() - startTime < duration) {
                    val elapsed = System.currentTimeMillis() - startTime
                    val progress = ((elapsed.toFloat() / duration) * 100).toInt().coerceIn(0, 100)

                    SideloadState.currentProgress = progress

                    val now = System.currentTimeMillis()
                    if (now - lastNotificationUpdateTime >= 1000 || progress == 100) {
                        val notification = NotificationCompat.Builder(this@SideloadService, channelId)
                            .setSmallIcon(android.R.drawable.stat_sys_download)
                            .setContentTitle("HuinyaGSI Sideloader")
                            .setContentText(stageText)
                            .setProgress(100, progress, false)
                            .setOngoing(true)
                            .setOnlyAlertOnce(true)
                            .build()
                        notificationManager.notify(4004, notification)
                        lastNotificationUpdateTime = now
                    }
                    delay(100)
                }
                SideloadState.currentProgress = 100
            }

            SideloadState.isInstalling = false
            isRunning = false
            stopForeground(STOP_FOREGROUND_REMOVE)

            Handler(Looper.getMainLooper()).post {
                Toast.makeText(this@SideloadService, "сайдлойдер хуйня ставь сам", Toast.LENGTH_LONG).show()
            }
            delay(1500)
            SideloadState.shouldFinish = true
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}

// 3. Класс самого приложения
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            var themeMode by remember { mutableStateOf("Dark") }
            val isDarkTheme = themeMode == "Dark"

            HuinyaGSITheme(darkTheme = isDarkTheme) {
                MainScreen(themeMode = themeMode, onThemeChange = { themeMode = it })
            }
        }
    }
}

val CustomShape = RoundedCornerShape(20.dp)
val FieldShape = RoundedCornerShape(16.dp)

class GbVisualTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        if (text.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val transformed = text.text + " GB"
        val offsetMapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int = offset
            override fun transformedToOriginal(offset: Int): Int {
                if (offset > text.length) return text.length
                return offset
            }
        }
        return TransformedText(AnnotatedString(transformed), offsetMapping)
    }
}

@Composable
fun MainScreen(themeMode: String, onThemeChange: (String) -> Unit) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var settingsSubScreen by remember { mutableStateOf("main") }
    val freeSpaceGb = remember { getFreeSpaceInGb() }
    var keepScreenOn by remember { mutableStateOf(false) }

    var fileName by remember { mutableStateOf("") }
    var isFileSelected by remember { mutableStateOf(false) }
    var userdataEnabled by remember { mutableStateOf(false) }
    var userdataSize by remember { mutableStateOf("") }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = {}
    )
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(SideloadState.shouldFinish) {
        if (SideloadState.shouldFinish) {
            SideloadState.shouldFinish = false
            (context as? android.app.Activity)?.finish()
        }
    }

    val view = LocalView.current
    DisposableEffect(keepScreenOn) {
        view.keepScreenOn = keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    BackHandler(enabled = selectedTab == 1) {
        if (settingsSubScreen == "about") settingsSubScreen = "main" else selectedTab = 0
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { innerPadding ->
        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = {
                if (targetState > initialState) {
                    (slideInHorizontally { width -> width } + fadeIn(tween(300))).togetherWith(
                        slideOutHorizontally { width -> -width } + fadeOut(tween(300))
                    )
                } else {
                    (slideInHorizontally { width -> -width } + fadeIn(tween(300))).togetherWith(
                        slideOutHorizontally { width -> width } + fadeOut(tween(300))
                    )
                }
            },
            label = "ScreenTransition",
            modifier = Modifier.fillMaxSize().padding(innerPadding).padding(16.dp)
        ) { targetTab ->
            if (targetTab == 0) {
                Column(modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp, top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(painter = painterResource(id = R.drawable.logo), contentDescription = "App Logo", modifier = Modifier.size(48.dp))
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(text = "HuinyaGSI Sideloader", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                        }
                        IconButton(onClick = { selectedTab = 1 }) {
                            Icon(imageVector = Icons.Outlined.Settings, contentDescription = "Settings", tint = MaterialTheme.colorScheme.onSurface)
                        }
                    }

                    SideloadTab(
                        context = context, freeSpaceGb = freeSpaceGb, fileName = fileName,
                        onFileNameChange = { fileName = it }, isFileSelected = isFileSelected,
                        onIsFileSelectedChange = { isFileSelected = it }, userdataEnabled = userdataEnabled,
                        onUserdataEnabledChange = { userdataEnabled = it }, userdataSize = userdataSize,
                        onUserdataSizeChange = { userdataSize = it }
                    )
                }
            } else {
                Column(modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.Start) {
                    IconButton(onClick = { if (settingsSubScreen == "about") settingsSubScreen = "main" else selectedTab = 0 }) {
                        Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onSurface)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(text = if (settingsSubScreen == "about") "About" else "Settings", fontSize = 28.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(bottom = 24.dp))

                    AnimatedContent(targetState = settingsSubScreen, label = "SettingsSubNav") { subScreen ->
                        if (subScreen == "main") {
                            SettingsMainTab(keepScreenOn = keepScreenOn, onKeepScreenOnChange = { keepScreenOn = it }, themeMode = themeMode, onThemeChange = onThemeChange, onNavigateToAbout = { settingsSubScreen = "about" })
                        } else {
                            AboutTab()
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SideloadTab(
    context: Context,
    freeSpaceGb: Float,
    fileName: String,
    onFileNameChange: (String) -> Unit,
    isFileSelected: Boolean,
    onIsFileSelectedChange: (Boolean) -> Unit,
    userdataEnabled: Boolean,
    onUserdataEnabledChange: (Boolean) -> Unit,
    userdataSize: String,
    onUserdataSizeChange: (String) -> Unit
) {
    val enteredSize = userdataSize.toFloatOrNull() ?: 0f
    val isStorageError = userdataEnabled && (enteredSize > freeSpaceGb)

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri: Uri? ->
            uri?.let {
                val name = getFileName(context, it)
                if (name.endsWith(".img") || name.endsWith(".img.xz") || name.endsWith(".zip")) {
                    onFileNameChange(name)
                    onIsFileSelectedChange(true)
                } else {
                    Toast.makeText(context, "Unsupported format! Choose .img, .img.xz or .zip", Toast.LENGTH_LONG).show()
                }
            }
        }
    )

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = CustomShape,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(text = "Installation", fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurface)

                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = if (SideloadState.isInstalling) "${SideloadState.currentStageText} (${SideloadState.currentProgress}%)" else fileName,
                        onValueChange = {},
                        readOnly = true,
                        shape = FieldShape,
                        placeholder = { Text("Select a file to be installed") },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isFileSelected && !SideloadState.isInstalling
                    )
                    if (!isFileSelected && !SideloadState.isInstalling) {
                        Box(modifier = Modifier.matchParentSize().clickable { filePickerLauncher.launch(arrayOf("*/*")) })
                    }
                }

                AnimatedVisibility(visible = SideloadState.isInstalling) {
                    LinearWavyProgressIndicator(
                        progress = { SideloadState.currentProgress / 100f },
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = {
                            // 1. Сразу меняем стейт в UI для мгновенного визуального отклика
                            SideloadState.isInstalling = true
                            SideloadState.currentStageText = "Initializing service..."
                            SideloadState.currentProgress = 0

                            // 2. Безопасный запуск службы через try-catch
                            val intent = Intent(context, SideloadService::class.java)
                            try {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    context.startForegroundService(intent)
                                } else {
                                    context.startService(intent)
                                }
                            } catch (e: Exception) {
                                e.printStackTrace()
                                Toast.makeText(context, "Error: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                                SideloadState.isInstalling = false
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = if (isStorageError || !isFileSelected || SideloadState.isInstalling) Color.Gray else MaterialTheme.colorScheme.primary),
                        enabled = isFileSelected && !isStorageError && !SideloadState.isInstalling
                    ) {
                        Text("Install", fontSize = 15.sp)
                    }

                    if (isFileSelected && !SideloadState.isInstalling) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                onFileNameChange("")
                                onIsFileSelectedChange(false)
                                onUserdataSizeChange("")
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary)
                        ) {
                            Text("Clear", fontSize = 15.sp)
                        }
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth().animateContentSize(),
            shape = CustomShape,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(modifier = Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(text = "Userdata size", fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurface)
                    Switch(checked = userdataEnabled, onCheckedChange = { if (!SideloadState.isInstalling) onUserdataEnabledChange(it) }, enabled = !SideloadState.isInstalling)
                }

                AnimatedVisibility(visible = userdataEnabled) {
                    OutlinedTextField(
                        value = userdataSize,
                        onValueChange = { input -> if (input.all { it.isDigit() }) onUserdataSizeChange(input) },
                        placeholder = { Text("Size in gigabytes") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = FieldShape,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isError = isStorageError,
                        enabled = !SideloadState.isInstalling,
                        visualTransformation = GbVisualTransformation(),
                        supportingText = if (isStorageError) {
                            { Text(text = "Size must be less than %.0f GB".format(freeSpaceGb), color = MaterialTheme.colorScheme.error) }
                        } else null
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsMainTab(
    keepScreenOn: Boolean,
    onKeepScreenOnChange: (Boolean) -> Unit,
    themeMode: String,
    onThemeChange: (String) -> Unit,
    onNavigateToAbout: () -> Unit
) {
    var themeMenuExpanded by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(modifier = Modifier.fillMaxWidth(), shape = CustomShape, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))) {
            Row(modifier = Modifier.fillMaxWidth().padding(16.dp).height(40.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(text = "Keep screen on", fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurface)
                Switch(checked = keepScreenOn, onCheckedChange = onKeepScreenOnChange)
            }
        }

        Card(modifier = Modifier.fillMaxWidth(), shape = CustomShape, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))) {
            Row(modifier = Modifier.fillMaxWidth().padding(16.dp).height(40.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(text = "Theme mode", fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurface)
                Box {
                    Text(text = themeMode, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { themeMenuExpanded = true }.padding(horizontal = 12.dp, vertical = 6.dp))
                    DropdownMenu(expanded = themeMenuExpanded, onDismissRequest = { themeMenuExpanded = false }) {
                        DropdownMenuItem(text = { Text("Light") }, onClick = { onThemeChange("Light"); themeMenuExpanded = false })
                        DropdownMenuItem(text = { Text("Dark") }, onClick = { onThemeChange("Dark"); themeMenuExpanded = false })
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth().clickable { onNavigateToAbout() }, shape = CustomShape, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))) {
            Row(modifier = Modifier.fillMaxWidth().padding(16.dp).height(40.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(imageVector = Icons.Outlined.Info, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(text = "About", fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurface)
                }
                Icon(imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun AboutTab() {
    var isCheckingUpdates by remember { mutableStateOf(false) }
    var showUpdateStatus by remember { mutableStateOf(false) }

    LaunchedEffect(isCheckingUpdates) {
        if (isCheckingUpdates) {
            delay(5000)
            isCheckingUpdates = false
            showUpdateStatus = true
        }
    }

    val logoSize by animateDpAsState(targetValue = if (isCheckingUpdates) 56.dp else 72.dp, animationSpec = tween(durationMillis = 300))

    Card(modifier = Modifier.fillMaxWidth().animateContentSize(), shape = CustomShape, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f))) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(modifier = Modifier.size(88.dp), contentAlignment = Alignment.Center) {
                if (isCheckingUpdates) CircularWavyProgressIndicator(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.primary)
                Image(painter = painterResource(id = R.drawable.logo), contentDescription = "App Logo", modifier = Modifier.size(logoSize))
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(text = "HuinyaGSI Sideloader", fontSize = 20.sp, fontWeight = FontWeight.Medium)
            Spacer(modifier = Modifier.height(2.dp))
            Text(text = "Version 1.0.0", fontSize = 17.sp)
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = "Check for updates", color = if (isCheckingUpdates) Color.Gray else MaterialTheme.colorScheme.primary, fontSize = 16.sp, modifier = Modifier.clickable(enabled = !isCheckingUpdates) { isCheckingUpdates = true }.padding(vertical = 4.dp, horizontal = 8.dp))
            if (isCheckingUpdates) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(text = "Checking...", fontSize = 12.sp, color = Color.Gray)
            } else if (showUpdateStatus) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(text = "Running latest version i think", fontSize = 12.sp, color = Color.Gray)
            }
        }
    }
}

fun getFileName(context: Context, uri: Uri): String {
    var result: String? = null
    if (uri.scheme == "content") {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index != -1) result = cursor.getString(index)
            }
        }
    }
    if (result == null) {
        result = uri.path
        val cut = result?.lastIndexOf('/') ?: -1
        if (cut != -1) result = result?.substring(cut + 1)
    }
    return result ?: "Unknown file"
}

fun getFreeSpaceInGb(): Float {
    val stat = StatFs(Environment.getDataDirectory().path)
    val bytesAvailable = stat.blockSizeLong * stat.availableBlocksLong
    return bytesAvailable / (1024f * 1024f * 1024f)
}

@Composable
fun HuinyaGSITheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colorScheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        if (darkTheme) {
            darkColorScheme(primary = Color(0xFFD0BCFF), error = Color(0xFFF2B8B5), surfaceVariant = Color(0xFF49454F))
        } else {
            lightColorScheme(primary = Color(0xFF6750A4), error = Color(0xFFB3261E), surfaceVariant = Color(0xFFE7E0EC))
        }
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}