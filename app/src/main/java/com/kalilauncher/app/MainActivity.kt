package com.kalilauncher.app

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.kalilauncher.app.proot.ProotRunner
import com.kalilauncher.app.proot.RootfsExtractor
import com.kalilauncher.app.shizuku.ShizukuHelper
import com.kalilauncher.app.shizuku.ShizukuStatus
import com.kalilauncher.app.ui.theme.KaliLauncherTheme
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {

    private lateinit var prootRunner: ProotRunner
    private val shizukuStatusState = mutableStateOf(ShizukuStatus.NOT_RUNNING)

    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == ShizukuHelper.REQUEST_CODE_SHIZUKU) {
                shizukuStatusState.value = if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    ShizukuStatus.READY
                } else {
                    ShizukuStatus.PERMISSION_REQUIRED
                }
            }
        }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        shizukuStatusState.value = ShizukuHelper.getStatus()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        shizukuStatusState.value = ShizukuStatus.NOT_RUNNING
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prootRunner = ProotRunner(this)

        Shizuku.addRequestPermissionResultListener(permissionResultListener)
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        shizukuStatusState.value = ShizukuHelper.getStatus()

        setContent {
            KaliLauncherTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF000000)
                ) {
                    KaliLauncherScreen(
                        prootRunner = prootRunner,
                        shizukuStatus = shizukuStatusState.value,
                        onRefreshShizuku = { shizukuStatusState.value = ShizukuHelper.getStatus() },
                        resolveFileName = { uri -> getFileName(uri) }
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        prootRunner.stopSession()
        Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
    }

    private fun getFileName(uri: Uri): String {
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) {
                return cursor.getString(idx) ?: "rootfs.tar.xz"
            }
        }
        return uri.lastPathSegment ?: "rootfs.tar.xz"
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun KaliLauncherScreen(
    prootRunner: ProotRunner,
    shizukuStatus: ShizukuStatus,
    onRefreshShizuku: () -> Unit,
    resolveFileName: (Uri) -> String
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()

    val isRunning by prootRunner.isRunning.collectAsState()
    val logs by prootRunner.logs.collectAsState()

    var selectedTab by remember { mutableStateOf(0) }
    var statusBanner by remember { mutableStateOf("Ready") }
    var isExtracting by remember { mutableStateOf(false) }
    var rootfsInstalled by remember { mutableStateOf(prootRunner.isRootfsInstalled()) }
    var bindSdcard by remember { mutableStateOf(true) }
    var commandInput by remember { mutableStateOf("") }
    val history = remember { mutableStateListOf<String>() }
    var historyIndex by remember { mutableStateOf(-1) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val noVncUrl = "http://127.0.0.1:6080/vnc.html?autoconnect=true&resize=scale"

    val listState = rememberLazyListState()
    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty() && selectedTab == 0) {
            listState.animateScrollToItem(logs.lastIndex)
        }
    }

    val runCurrentCommand: () -> Unit = {
        val cmd = commandInput.trim()
        if (isRunning && cmd.isNotEmpty()) {
            history.add(cmd)
            historyIndex = history.size
            commandInput = ""
            scope.launch { prootRunner.sendCommand(cmd) }
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val fileName = resolveFileName(uri)
            isExtracting = true
            statusBanner = "Extracting $fileName ..."
            scope.launch {
                val result = RootfsExtractor.extract(
                    context = context,
                    uri = uri,
                    fileName = fileName,
                    targetDir = prootRunner.rootfsDir
                ) { count, entry ->
                    statusBanner = "Extracted $count ($entry)"
                }
                isExtracting = false
                result.onSuccess { total ->
                    rootfsInstalled = prootRunner.isRootfsInstalled()
                    statusBanner = "Extracted $total entries."
                }.onFailure { err ->
                    statusBanner = "Error: ${err.message}"
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF000000))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Compact Termux-style top toolbar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "KaliLauncher",
                    color = Color(0xFF367BF0),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                val shizukuTag = when (shizukuStatus) {
                    ShizukuStatus.READY -> "Shizuku:ON"
                    ShizukuStatus.PERMISSION_REQUIRED -> "Shizuku:PERM"
                    ShizukuStatus.NOT_RUNNING -> "Shizuku:OFF"
                }
                Text(
                    text = "$shizukuTag | ${if (rootfsInstalled) "Rootfs:OK" else "No Rootfs"} | $statusBanner",
                    color = Color(0xFF8B949E),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    maxLines = 1
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (shizukuStatus == ShizukuStatus.PERMISSION_REQUIRED) {
                    TextButton(
                        onClick = { ShizukuHelper.requestPermission() },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) { Text("SHIZUKU", fontSize = 11.sp, fontFamily = FontFamily.Monospace) }
                } else if (shizukuStatus == ShizukuStatus.READY) {
                    TextButton(
                        onClick = {
                            scope.launch {
                                val res = ShizukuHelper.disablePhantomProcessKiller()
                                statusBanner = res.fold({ "Killer OFF" }, { it.message ?: "Err" })
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) { Text("NO-KILL", fontSize = 11.sp, fontFamily = FontFamily.Monospace) }
                } else {
                    TextButton(
                        onClick = onRefreshShizuku,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) { Text("CHK", fontSize = 11.sp, fontFamily = FontFamily.Monospace) }
                }

                TextButton(
                    enabled = !isExtracting && !isRunning,
                    onClick = { filePicker.launch(arrayOf("*/*")) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) { Text(if (isExtracting) "..." else "IMPORT", fontSize = 11.sp, fontFamily = FontFamily.Monospace) }

                Button(
                    enabled = !isExtracting,
                    onClick = {
                        if (isRunning) prootRunner.stopSession()
                        else scope.launch { prootRunner.startSession(bindSdcard = bindSdcard) }
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text(if (isRunning) "STOP" else "START", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }

        // Compact Tabs
        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = Color(0xFF0D1117),
            modifier = Modifier.height(36.dp)
        ) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("TERMINAL", fontSize = 11.sp, fontFamily = FontFamily.Monospace) }
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("DESKTOP (GUI)", fontSize = 11.sp, fontFamily = FontFamily.Monospace) }
            )
        }

        if (selectedTab == 0) {
            // Full Termux-like black terminal canvas
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color(0xFF000000))
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    items(logs) { line ->
                        val lineColor = when {
                            line.startsWith("$ ") -> Color(0xFF00E676)
                            line.startsWith("[+]") -> Color(0xFF58A6FF)
                            line.startsWith("[!]") -> Color(0xFFF85149)
                            line.startsWith("[*]") -> Color(0xFFD29922)
                            else -> Color(0xFFE6EDF3)
                        }
                        Text(
                            text = line,
                            color = lineColor,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )
                    }
                }
            }

            // Termux-style Extra Keys Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF161B22), RoundedCornerShape(6.dp))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val keys = listOf(
                    "CTRL+C" to { scope.launch { prootRunner.sendInterrupt() } },
                    "TAB" to { commandInput += "\t" },
                    "↑" to {
                        if (history.isNotEmpty()) {
                            historyIndex = (historyIndex - 1).coerceAtLeast(0)
                            commandInput = history[historyIndex]
                        }
                    },
                    "↓" to {
                        if (history.isNotEmpty()) {
                            historyIndex = (historyIndex + 1).coerceAtMost(history.size)
                            commandInput = if (historyIndex < history.size) history[historyIndex] else ""
                        }
                    },
                    "/" to { commandInput += "/" },
                    "-" to { commandInput += "-" },
                    "|" to { commandInput += "|" },
                    "~" to { commandInput += "~" },
                    "&&" to { commandInput += " && " },
                    "CLEAR" to { prootRunner.clearLogs() }
                )
                keys.forEach { (label, action) ->
                    Box(
                        modifier = Modifier
                            .background(Color(0xFF21262D), RoundedCornerShape(4.dp))
                            .clickable { action() }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = label,
                            color = Color(0xFFE6EDF3),
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            // Prompt input row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0D1117), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "root@kali:~# ",
                    color = Color(0xFF00E676),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = commandInput,
                    onValueChange = { commandInput = it },
                    singleLine = true,
                    textStyle = LocalTextStyle.current.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = Color.White
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { runCurrentCommand() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        cursorColor = Color(0xFF00E676)
                    ),
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    enabled = isRunning && commandInput.isNotBlank(),
                    onClick = { runCurrentCommand() }
                ) {
                    Text("↵", color = Color(0xFF00E676), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
        } else {
            // Desktop (noVNC WebView)
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        enabled = isRunning,
                        onClick = {
                            scope.launch {
                                prootRunner.sendCommand(
                                    "if command -v apt >/dev/null 2>&1; then " +
                                        "apt update && apt install -y xfce4 xfce4-terminal tigervnc-standalone-server novnc websockify; " +
                                        "elif command -v apk >/dev/null 2>&1; then " +
                                        "apk update && apk add xfce4 xfce4-terminal tigervnc py3-websockify novnc; fi"
                                )
                                selectedTab = 0
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Install XFCE", fontSize = 11.sp) }

                    Button(
                        enabled = isRunning,
                        onClick = {
                            scope.launch {
                                prootRunner.sendCommand(
                                    "export DISPLAY=:1; " +
                                        "vncserver -kill :1 2>/dev/null || true; " +
                                        "vncserver :1 -geometry 1280x720 -SecurityTypes None --I-KNOW-THIS-IS-INSECURE & " +
                                        "sleep 2; " +
                                        "websockify --web=/usr/share/novnc 6080 127.0.0.1:5901 &"
                                )
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Start GUI", fontSize = 11.sp) }

                    OutlinedButton(onClick = { webViewRef?.loadUrl(noVncUrl) }) {
                        Text("Reload", fontSize = 11.sp)
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color(0xFF070A0F), RoundedCornerShape(8.dp))
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.useWideViewPort = true
                                settings.loadWithOverviewMode = true
                                webViewClient = WebViewClient()
                                loadUrl(noVncUrl)
                                webViewRef = this
                            }
                        }
                    )
                }

                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("vnc://127.0.0.1:5901")))
                        }.onFailure {
                            statusBanner = "Install AVNC for external VNC."
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Open in External VNC App (127.0.0.1:5901)", fontSize = 12.sp)
                }
            }
        }
    }
}
