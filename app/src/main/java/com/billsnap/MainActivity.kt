package com.billsnap

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.billsnap.auth.BiometricGate
import com.billsnap.export.CsvExporter
import com.billsnap.settings.SettingsRepository
import com.billsnap.ui.BillEditScreen
import com.billsnap.ui.BillListScreen
import com.billsnap.ui.BillViewModel
import com.billsnap.ui.CropScreen
import com.billsnap.ui.SettingsScreen
import com.billsnap.ui.theme.BillSnapTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID

class MainActivity : FragmentActivity() {
    private val vm: BillViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()
        setContent {
            BillSnapTheme {
                AppRoot(vm = vm, activity = this)
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
            }
        }
    }
}

@Composable
private fun AppRoot(vm: BillViewModel, activity: FragmentActivity) {
    val context = LocalContext.current
    val settingsRepo = remember { SettingsRepository(context) }
    val settings by settingsRepo.settings.collectAsState(initial = com.billsnap.settings.AppSettings())
    var unlocked by remember { mutableStateOf(false) }

    LaunchedEffect(settings.biometricLock) {
        if (!settings.biometricLock || !BiometricGate.isAvailable(activity)) {
            unlocked = true
        }
    }

    if (!unlocked) {
        LockScreen(onUnlock = {
            BiometricGate.prompt(
                activity,
                onSuccess = { unlocked = true },
                onFail = { /* stays locked */ }
            )
        })
        LaunchedEffect(Unit) {
            BiometricGate.prompt(
                activity,
                onSuccess = { unlocked = true },
                onFail = {}
            )
        }
    } else {
        AppNav(vm = vm, settingsRepo = settingsRepo)
    }
}

@Composable
private fun LockScreen(onUnlock: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Icon(
                Icons.Default.Lock, null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Text("BillSnap is locked", style = MaterialTheme.typography.titleLarge)
            Button(onClick = onUnlock) { Text("Unlock") }
        }
    }
}

@Composable
private fun AppNav(vm: BillViewModel, settingsRepo: SettingsRepository) {
    val nav = rememberNavController()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val pendingCapture = remember { PendingCapture() }

    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val file = pendingCapture.file
        if (success && file != null && file.exists()) {
            val encoded = URLEncoder.encode(file.absolutePath, StandardCharsets.UTF_8.toString())
            nav.navigate("crop/$encoded")
        } else {
            file?.delete()
        }
        pendingCapture.reset()
    }

    val requestCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera(context, pendingCapture, takePicture)
    }

    val bills by vm.bills.collectAsState(initial = emptyList())
    val exportCsv = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(CsvExporter.toCsv(bills).toByteArray())
                }
            }
        }
    }

    NavHost(navController = nav, startDestination = "list") {
        composable("list") {
            BillListScreen(
                vm = vm,
                onScanBill = {
                    val granted = ContextCompat.checkSelfPermission(
                        context, Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) launchCamera(context, pendingCapture, takePicture)
                    else requestCamera.launch(Manifest.permission.CAMERA)
                },
                onManualAdd = {
                    vm.clearDraft()
                    nav.navigate("edit/0")
                },
                onOpen = { id -> nav.navigate("edit/$id") },
                onSettings = { nav.navigate("settings") },
                onExport = {
                    exportCsv.launch("billsnap_${System.currentTimeMillis()}.csv")
                }
            )
        }
        composable(
            "crop/{encodedPath}",
            arguments = listOf(navArgument("encodedPath") { type = NavType.StringType })
        ) { entry ->
            val encoded = entry.arguments?.getString("encodedPath") ?: return@composable
            val path = java.net.URLDecoder.decode(encoded, StandardCharsets.UTF_8.toString())
            CropScreen(
                imagePath = path,
                onConfirm = { finalPath ->
                    vm.processImage(context, finalPath)
                    nav.navigate("edit/0") {
                        popUpTo("list")
                    }
                },
                onCancel = {
                    File(path).delete()
                    nav.popBackStack()
                }
            )
        }
        composable(
            "edit/{billId}",
            arguments = listOf(navArgument("billId") { type = NavType.LongType })
        ) { entry ->
            val id = entry.arguments?.getLong("billId") ?: 0L
            BillEditScreen(
                vm = vm,
                billId = id.takeIf { it > 0 },
                onBack = { nav.popBackStack() }
            )
        }
        composable("settings") {
            SettingsScreen(
                settingsFlow = settingsRepo.settings,
                repo = settingsRepo,
                onBack = { nav.popBackStack() }
            )
        }
    }

    LaunchedEffect(Unit) {
        val intentBillId = (context as? MainActivity)?.intent?.getLongExtra("billId", -1L) ?: -1L
        if (intentBillId > 0) {
            (context as? MainActivity)?.intent?.removeExtra("billId")
            nav.navigate("edit/$intentBillId")
        }
    }
}

private class PendingCapture(var file: File? = null, var uri: Uri? = null) {
    fun reset() { file = null; uri = null }
}

private fun launchCamera(
    context: Context,
    pending: PendingCapture,
    launcher: androidx.activity.result.ActivityResultLauncher<Uri>
) {
    val dir = File(context.filesDir, "bills").apply { mkdirs() }
    val file = File(dir, "bill_${UUID.randomUUID()}.jpg")
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    pending.file = file
    pending.uri = uri
    launcher.launch(uri)
}
