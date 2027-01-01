package com.wshuai.liyue

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.wshuai.liyue.ui.AppTheme
import com.wshuai.liyue.ui.MainScreen
import com.wshuai.liyue.player.PlayerConnection
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.refreshLibrary() }

    /** Set when the media notification is tapped, so the full player opens. */
    private val openPlayer = MutableStateFlow(false)

    /** The app is always dark, whatever the phone is set to; sheets and dialogs look at this too. */
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(newBase)
        applyOverrideConfiguration(android.content.res.Configuration().apply { uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The system's icons have to be light as well.
        val dark = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(dark, dark)
        askPermissions()
        openPlayer.value = savedInstanceState?.getBoolean(KEY_PLAYER_OPEN, false) ?: false
        if (savedInstanceState == null) {
            handleShare(intent)
            handlePlayerIntent(intent)
        }
        setContent {
            AppTheme {
                MainScreen(vm, onOpen = ::playInApp, openPlayer = openPlayer)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        PlayerConnection.connect(this)
    }

    override fun onStop() {
        PlayerConnection.release()   // playback continues in PlaybackService
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
        handlePlayerIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(KEY_PLAYER_OPEN, openPlayer.value)
        super.onSaveInstanceState(outState)
    }

    private fun handlePlayerIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_PLAYER, false) == true) openPlayer.value = true
    }

    /** Links shared from the YouTube / Spotify apps. */
    private fun handleShare(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let {
                // Show the search page and start searching, so the share visibly does something.
                vm.editQuery(it.take(2048))
                vm.shared.value++
                vm.runSearch()
            }
        }
    }

    private fun askPermissions() {
        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            // Needed to list songs saved before a reinstall (files we no longer "own").
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.READ_MEDIA_AUDIO)
            else add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (wanted.isNotEmpty()) permissionLauncher.launch(wanted.toTypedArray())
    }

    /** Plays a finished download in the built-in player (works offline). */
    private fun playInApp(uriString: String) {
        if (Storage.isVideo(uriString) || "/video/" in uriString) return openVideo(Uri.parse(uriString))
        Storage.playableUri(this, Uri.parse(uriString)) { uri ->
            runOnUiThread {
                if (uri == null) {
                    Toast.makeText(this, tr("已保存到 ${Storage.displayPath}", "Saved in ${Storage.displayPath}"), Toast.LENGTH_SHORT).show()
                    return@runOnUiThread
                }
                vm.playDownloaded(uri) {
                    Toast.makeText(this, tr("找不到这首歌：${Storage.displayPath}", "Song not found in ${Storage.displayPath}"), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /** Videos open in the phone's own player. */
    private fun openVideo(saved: Uri) = Storage.playableUri(this, saved) { uri ->
        runOnUiThread {
            try {
                startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(requireNotNull(uri), "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch (e: Exception) {
                Toast.makeText(this, tr("已保存到 ${Storage.videoPath}，在相册里打开", "Saved in ${Storage.videoPath}; open it from your gallery"), Toast.LENGTH_LONG).show()
            }
        }
    }

    companion object {
        const val EXTRA_OPEN_PLAYER = "open_player"
        private const val KEY_PLAYER_OPEN = "player_sheet_open"
    }
}
