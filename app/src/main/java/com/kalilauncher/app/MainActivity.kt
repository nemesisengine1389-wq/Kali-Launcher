package com.kalilauncher.app

import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
                    color = MaterialTheme.colorScheme.background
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

    var statusBanner by remember { mutableStateOf("Ready. Select Kali rootfs (.tar.xz / .tar.gz) to start.") }
    var isExtracting by remember { mutableStateOf(false) }
    var rootfsInstalled by remember { mutableStateOf(prootRunner.isRootfsInstalled()) }
    var bindSdcard by remember { mutableStateOf(true) }
    var commandInput by remember { mutableStateOf("") }

    val listState = rememberLazyListState()
    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) {
            listState.animateScrollToItem(logs.lastIndex)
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
                    statusBanner = "Extracted $count files ($entry)"
                }
                isExtracting = false
                result.onSuccess { total ->
                    rootfsInstalled = prootRunner.isRootfsInstalled()
                    statusBanner = "Done! Extracted $total entries."
                }.onFailure { err ->
                    statusBanner = "Extraction failed: ${err.message}"
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "KaliLauncher (PRoot + Shizuku)",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground
        )

        // Shizuku Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val label = when (shizukuStatus) {
                    ShizukuStatus.READY -> "Shizuku: Connected"
                    ShizukuStatus.PERMISSION_REQUIRED -> "Shizuku: Permission needed"
                    ShizukuStatus.NOT_RUNNING -> "Shizuku: Not running (Optional)"
                }
                Text(label, fontWeight = FontWeight.SemiBold)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (shizukuStatus) {
                        ShizukuStatus.READY -> {
                            Button(onClick = {
                                scope.launch {
                                    val res = ShizukuHelper.disablePhantomProcessKiller()
                                    statusBanner = res.getOrElse { "Shizuku error: ${it.message}" }
                                }
                            }) {
                                Text("Disable Phantom Killer")
                            }
                        }
                        ShizukuStatus.PERMISSION_REQUIRED -> {
                            Button(onClick = { ShizukuHelper.requestPermission() }) {
                                Text("Grant Shizuku")
                            }
                        }
                        ShizukuStatus.NOT_RUNNING -> {
                            OutlinedButton(onClick = onRefreshShizuku) {
                                Text("Recheck Shizuku")
                            }
                        }
                    }
                }
            }
        }

        // Rootfs & Launch Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (rootfsInstalled) "Rootfs: Installed" else "Rootfs: Not installed",
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = statusBanner,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Checkbox(checked = bindSdcard, onCheckedChange = { bindSdcard = it })
                    Text("Mount /sdcard to /mnt/sdcard", fontSize = 13.sp)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !isExtracting && !isRunning,
                        onClick = { filePicker.launch(arrayOf("*/*")) }
                    ) {
                        Text(if (isExtracting) "Extracting..." else "Import rootfs")
                    }

                    Button(
                        enabled = !isExtracting,
                        onClick = {
                            if (isRunning) {
                                prootRunner.stopSession()
                            } else {
                                scope.launch {
                                    prootRunner.startSession(bindSdcard = bindSdcard)
                                }
                            }
                        }
                    ) {
                        Text(if (isRunning) "Stop Kali" else "Start Kali")
                    }
                }
            }
        }

        // Terminal Output
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color(0xFF070A0F), RoundedCornerShape(10.dp))
                .padding(10.dp)
        ) {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                items(logs) { line ->
                    Text(
                        text = line,
                        color = Color(0xFF7EE787),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                }
            }
        }

        // Command Input
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = commandInput,
                onValueChange = { commandInput = it },
                placeholder = { Text("Enter command (e.g. uname -a)") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(
                enabled = isRunning && commandInput.isNotBlank(),
                onClick = {
                    val cmd = commandInput
                    commandInput = ""
                    scope.launch { prootRunner.sendCommand(cmd) }
                }
            ) {
                Text("Run")
            }
        }
    }
}
