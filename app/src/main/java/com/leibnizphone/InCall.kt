package com.leibnizphone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person as SystemPerson
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon as SystemIcon
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.telecom.Call as TelecomCall
import android.telecom.CallAudioState
import android.telecom.CallScreeningService
import android.telecom.InCallService
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMerge
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.SwapCalls
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val CHANNEL_INCOMING = "incoming"
private const val CHANNEL_ONGOING = "ongoing"
// Separate ids: an answered call must not keep the pop-up of the ringing one.
private const val NOTIFICATION_INCOMING = 1
private const val NOTIFICATION_ONGOING = 2
private const val ACTION_ANSWER = "com.leibnizphone.ANSWER"
private const val ACTION_HANG_UP = "com.leibnizphone.HANG_UP"

/** Call as last reported by Telecom: a new copy is made at every change so that Compose notices. */
class LiveCall(val call: TelecomCall, val waiting: String? = null) {
    @Suppress("DEPRECATION")
    val state = call.state
    val number: String = call.details.handle?.schemeSpecificPart.orEmpty()
    val conference = call.details.hasProperty(TelecomCall.Details.PROPERTY_CONFERENCE)
    val isChild = call.parent != null
    val connected = call.details.connectTimeMillis
    val canHold = call.details.can(TelecomCall.Details.CAPABILITY_HOLD)
    val canMerge = call.conferenceableCalls.isNotEmpty() || call.details.can(TelecomCall.Details.CAPABILITY_MERGE_CONFERENCE)

    fun merge() = call.conferenceableCalls.firstOrNull()?.let(call::conference) ?: call.mergeConference()
}

/** Bound by the system while this is the default phone app and there is a call. */
class PhoneCallService : InCallService() {
    companion object {
        val live = mutableStateListOf<LiveCall>()
        var audio by mutableStateOf<CallAudioState?>(null)
        var service: PhoneCallService? = null

        /** The call the screen is about: a ringing one first, then the one being talked on. */
        val main get() = visible.minByOrNull {
            when (it.state) {
                TelecomCall.STATE_RINGING -> 0
                TelecomCall.STATE_HOLDING -> 2
                TelecomCall.STATE_DISCONNECTED, TelecomCall.STATE_DISCONNECTING -> 3
                else -> 1
            }
        }
        val visible get() = live.filter { !it.isChild }
    }

    private val callback = object : TelecomCall.Callback() {
        override fun onStateChanged(call: TelecomCall, state: Int) = update(call)
        override fun onDetailsChanged(call: TelecomCall, details: TelecomCall.Details) = update(call)
        override fun onParentChanged(call: TelecomCall, parent: TelecomCall?) = update(call)
        override fun onConferenceableCallsChanged(call: TelecomCall, conferenceable: List<TelecomCall>) = update(call)
        override fun onPostDialWait(call: TelecomCall, remaining: String) = update(call, remaining)
    }

    private fun update(call: TelecomCall, waiting: String? = null) {
        val i = live.indexOfFirst { it.call == call }
        if (i >= 0) live[i] = LiveCall(call, waiting ?: live[i].waiting) // other updates must not drop a pending question
        notifyCall()
    }

    override fun onCreate() {
        super.onCreate()
        service = this
        getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
            // Silent: Telecom plays the ringtone.
            NotificationChannel(CHANNEL_INCOMING, getString(R.string.incoming_calls), NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null) },
            NotificationChannel(CHANNEL_ONGOING, getString(R.string.ongoing_calls), NotificationManager.IMPORTANCE_LOW),
        ))
    }

    override fun onDestroy() {
        live.clear()
        service = null
        getSystemService(NotificationManager::class.java).cancelAll()
        super.onDestroy()
    }

    override fun onCallAdded(call: TelecomCall) {
        call.registerCallback(callback)
        live += LiveCall(call)
        notifyCall()
        val ringing = live.last().state == TelecomCall.STATE_RINGING
        // A ringing call shows up through its notification, unless notifications were turned off.
        if (!ringing || !getSystemService(NotificationManager::class.java).areNotificationsEnabled()) startActivity(screen())
    }

    override fun onCallRemoved(call: TelecomCall) {
        call.unregisterCallback(callback)
        live.removeAll { it.call == call }
        notifyCall()
    }

    override fun onBringToForeground(showDialpad: Boolean) = startActivity(screen())

    @Deprecated("Deprecated in Java")
    override fun onCallAudioStateChanged(state: CallAudioState) { audio = state }

    private fun screen() = Intent(this, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun action(name: String) = PendingIntent.getBroadcast(
        this, 0, Intent(name, null, this, CallActionReceiver::class.java), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun notifyCall() {
        val manager = getSystemService(NotificationManager::class.java)
        val shown = main ?: return manager.cancelAll()
        val ringing = shown.state == TelecomCall.STATE_RINGING
        val name = callerName(this, shown)
        val open = PendingIntent.getActivity(this, 0, screen(), PendingIntent.FLAG_IMMUTABLE)
        val icon = SystemIcon.createWithResource(this, R.drawable.ic_call)
        val builder = Notification.Builder(this, if (ringing) CHANNEL_INCOMING else CHANNEL_ONGOING)
            .setSmallIcon(icon).setContentTitle(name)
            .setContentText(getString(if (ringing) R.string.incoming_call else R.string.ongoing_call))
            .setContentIntent(open).setOngoing(true).setCategory(Notification.CATEGORY_CALL)
        if (ringing) builder.setFullScreenIntent(open, true)
        if (ringing && Build.VERSION.SDK_INT >= 31) builder.setStyle(
            Notification.CallStyle.forIncomingCall(SystemPerson.Builder().setName(name).setImportant(true).build(), action(ACTION_HANG_UP), action(ACTION_ANSWER))
        ) else {
            builder.addAction(Notification.Action.Builder(icon, getString(if (ringing) R.string.decline else R.string.hang_up), action(ACTION_HANG_UP)).build())
            if (ringing) builder.addAction(Notification.Action.Builder(icon, getString(R.string.answer), action(ACTION_ANSWER)).build())
        }
        manager.cancel(if (ringing) NOTIFICATION_ONGOING else NOTIFICATION_INCOMING)
        manager.notify(if (ringing) NOTIFICATION_INCOMING else NOTIFICATION_ONGOING, builder.build())
    }
}

/** Buttons of the call notification. */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val live = PhoneCallService.main ?: return
        if (intent.action == ACTION_ANSWER) {
            answer(live)
            context.startActivity(Intent(context, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else hangUp(live)
    }
}

/** Turns away callers that hide their number when the user asked for it. */
class ScreeningService : CallScreeningService() {
    override fun onScreenCall(details: TelecomCall.Details) {
        val hidden = details.handlePresentation != TelecomManager.PRESENTATION_ALLOWED || details.handle?.schemeSpecificPart.isNullOrBlank()
        val incoming = details.callDirection == TelecomCall.Details.DIRECTION_INCOMING
        val block = incoming && hidden && Store(this, "settings").flag(BLOCK_UNKNOWN, false)
        respondToCall(details, CallResponse.Builder().setDisallowCall(block).setRejectCall(block).setSkipNotification(block).build())
    }
}

private fun answer(live: LiveCall) = live.call.answer(VideoProfile.STATE_AUDIO_ONLY)

private fun hangUp(live: LiveCall) =
    if (live.state == TelecomCall.STATE_RINGING) live.call.reject(false, null) else live.call.disconnect()

private fun callerName(context: Context, live: LiveCall): String = when {
    live.conference -> context.getString(R.string.conference)
    live.number.isBlank() -> context.getString(R.string.private_number)
    live.call.details.handle?.scheme == "voicemail" -> context.getString(R.string.voicemail)
    else -> savedName(context, live.number) ?: Stores(context).tag(live.number)
        ?: live.call.details.callerDisplayName?.ifBlank { null } ?: formatNumber(live.number)
}

/** Incoming and ongoing call screen, shown over the lock screen. */
class CallActivity : ComponentActivity() {
    private val proximity by lazy {
        getSystemService(PowerManager::class.java).run {
            if (isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK))
                newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "leibnizphone:call") else null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        enableEdgeToEdge()
        setContent {
            PhoneTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val live = PhoneCallService.main
                    val route = PhoneCallService.audio?.route
                    LaunchedEffect(live?.state, route) {
                        // The screen goes dark against the ear, not while ringing or on speaker.
                        val near = live != null && live.state != TelecomCall.STATE_RINGING &&
                            (route == CallAudioState.ROUTE_EARPIECE || route == CallAudioState.ROUTE_WIRED_HEADSET)
                        holdProximity(near)
                        if (live == null) {
                            delay(800) // time to read "Chiamata terminata"
                            finishAndRemoveTask()
                        }
                    }
                    CallScreen(live)
                }
            }
        }
    }

    private fun holdProximity(on: Boolean) {
        val lock = proximity ?: return
        if (on && !lock.isHeld) lock.acquire(4 * 60 * 60 * 1000L)
        else if (!on && lock.isHeld) lock.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)
    }

    override fun onDestroy() {
        holdProximity(false)
        super.onDestroy()
    }
}

@Composable
private fun CallScreen(live: LiveCall?) {
    val context = LocalContext.current
    if (live == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(R.string.call_ended), fontSize = 21.sp) }
        return
    }
    val name = produceState("", live.number, live.conference) { value = withContext(Dispatchers.IO) { callerName(context, live) } }.value
    val others = PhoneCallService.visible.filter { it.call != live.call }
    Column(Modifier.fillMaxSize().systemBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        for (other in others) {
            val otherName = produceState("", other.number) { value = withContext(Dispatchers.IO) { callerName(context, other) } }.value
            Text(stringResource(R.string.on_hold, otherName), Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(60.dp))
        Text(name, Modifier.padding(horizontal = 24.dp), fontSize = 32.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (!live.conference && live.number.isNotBlank() && name != formatNumber(live.number)) Text(
            formatNumber(live.number), Modifier.padding(top = 6.dp), fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(status(live), Modifier.padding(top = 10.dp), fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        when (live.state) {
            TelecomCall.STATE_RINGING -> Incoming(live)
            TelecomCall.STATE_SELECT_PHONE_ACCOUNT -> ChooseSim(live)
            else -> Ongoing(live, others)
        }
    }
    var answered by remember(live.waiting) { mutableStateOf(false) }
    if (live.waiting != null && !answered) {
        fun proceed(send: Boolean) { answered = true; live.call.postDialContinue(send) }
        BottomDialog("", { proceed(false) }) {
            Text(stringResource(R.string.send_tones, live.waiting), Modifier.padding(horizontal = 25.dp).padding(bottom = 22.dp), fontSize = 16.sp)
            DialogButtons({ proceed(false) }, R.string.send) { proceed(true) }
        }
    }
}

@Composable
private fun status(live: LiveCall): String {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(live.connected) {
        while (true) {
            now = System.currentTimeMillis()
            delay(500)
        }
    }
    return when (live.state) {
        TelecomCall.STATE_RINGING -> stringResource(R.string.incoming_call)
        TelecomCall.STATE_HOLDING -> stringResource(R.string.held)
        TelecomCall.STATE_ACTIVE -> clock(((now - live.connected) / 1000).coerceAtLeast(0))
        TelecomCall.STATE_SELECT_PHONE_ACCOUNT -> stringResource(R.string.choose_sim)
        TelecomCall.STATE_DISCONNECTING, TelecomCall.STATE_DISCONNECTED ->
            live.call.details.disconnectCause?.label?.toString()?.ifBlank { null } ?: stringResource(R.string.call_ended)
        else -> stringResource(R.string.calling)
    }
}

@Composable
private fun ColumnScope.Incoming(live: LiveCall) {
    val context = LocalContext.current
    var replies by remember { mutableStateOf(false) }
    Spacer(Modifier.weight(1f))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        BigButton(Icons.Filled.CallEnd, R.string.decline, Red) { hangUp(live) }
        BigButton(Icons.Filled.Call, R.string.answer, Green) { answer(live) }
    }
    val canReply = live.number.isNotBlank() && live.call.details.can(TelecomCall.Details.CAPABILITY_RESPOND_VIA_TEXT)
    TextButton({ replies = true }, Modifier.padding(vertical = 24.dp), enabled = canReply) {
        if (canReply) Text(stringResource(R.string.send_message), fontSize = 16.sp, color = MaterialTheme.colorScheme.onBackground)
    }
    if (replies) ChoiceDialog(
        stringResource(R.string.quick_replies), remember { Stores(context).quickReplies(context) }.map { it to { live.call.reject(true, it) } },
    ) { replies = false }
}

@Composable
private fun ColumnScope.ChooseSim(live: LiveCall) {
    val context = LocalContext.current
    val telecom = context.getSystemService(TelecomManager::class.java)
    @Suppress("DEPRECATION")
    val accounts = live.call.details.intentExtras?.getParcelableArrayList<PhoneAccountHandle>(TelecomCall.AVAILABLE_PHONE_ACCOUNTS)
        ?: live.call.details.extras?.getParcelableArrayList<PhoneAccountHandle>(TelecomCall.AVAILABLE_PHONE_ACCOUNTS)
        ?: remember { runCatching { telecom.callCapablePhoneAccounts }.getOrDefault(emptyList()) }
    Spacer(Modifier.height(24.dp))
    Section {
        for (account in accounts) ItemRow(
            telecom.getPhoneAccount(account)?.label?.toString().orEmpty(), onClick = { live.call.phoneAccountSelected(account, false) },
        )
    }
    Spacer(Modifier.weight(1f))
    BigButton(Icons.Filled.CallEnd, R.string.hang_up, Red) { hangUp(live) }
    Spacer(Modifier.height(48.dp))
}

@Suppress("DEPRECATION") // the replacement for audio routes needs Android 14
@Composable
private fun ColumnScope.Ongoing(live: LiveCall, others: List<LiveCall>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val service = PhoneCallService.service
    val audio = PhoneCallService.audio
    var keypad by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    var routes by remember { mutableStateOf(false) }
    Spacer(Modifier.weight(1f))
    if (keypad) {
        Text(typed, fontSize = 28.sp, maxLines = 1)
        Keypad(showSounds = false) { key ->
            typed += key
            live.call.playDtmfTone(key)
            scope.launch { delay(150); live.call.stopDtmfTone() }
        }
    }
    if (!keypad) Row(Modifier.padding(horizontal = 16.dp)) {
        if (others.isEmpty()) Toggle(Icons.Filled.Add, R.string.add_call, false) {
            context.startActivity(Intent(Intent.ACTION_DIAL, null, context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else Toggle(Icons.Filled.SwapCalls, R.string.swap, false) { others.first().call.unhold() }
        if (live.canMerge) Toggle(Icons.AutoMirrored.Filled.CallMerge, R.string.merge, false) { live.merge() }
        else {
            val held = live.state == TelecomCall.STATE_HOLDING
            Toggle(Icons.Filled.Pause, R.string.hold, held, live.canHold) { if (held) live.call.unhold() else live.call.hold() }
        }
        val bluetooth = audio != null && audio.supportedRouteMask and CallAudioState.ROUTE_BLUETOOTH != 0
        Toggle(Icons.Filled.Bluetooth, R.string.bluetooth, audio?.route == CallAudioState.ROUTE_BLUETOOTH, bluetooth) { routes = true }
    }
    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        val speaker = audio?.route == CallAudioState.ROUTE_SPEAKER
        Toggle(Icons.AutoMirrored.Filled.VolumeUp, R.string.speaker, speaker) {
            service?.setAudioRoute(if (speaker) CallAudioState.ROUTE_WIRED_OR_EARPIECE else CallAudioState.ROUTE_SPEAKER)
        }
        Toggle(Icons.Filled.MicOff, R.string.mute, audio?.isMuted == true) { service?.setMuted(audio?.isMuted != true) }
        Toggle(Icons.Filled.Dialpad, R.string.keypad, keypad) { keypad = !keypad }
    }
    Spacer(Modifier.height(16.dp))
    BigButton(Icons.Filled.CallEnd, R.string.hang_up, Red) { hangUp(live) }
    Spacer(Modifier.height(48.dp))
    if (routes) ChoiceDialog(
        stringResource(R.string.audio_output),
        audio?.supportedBluetoothDevices.orEmpty().map { device ->
            // The name needs the Bluetooth permission, which a phone app can do without.
            (runCatching { device.name }.getOrNull() ?: stringResource(R.string.bluetooth)) to { service?.requestBluetoothAudio(device); Unit }
        } + listOf(
            stringResource(R.string.speaker) to { service?.setAudioRoute(CallAudioState.ROUTE_SPEAKER); Unit },
            stringResource(R.string.phone) to { service?.setAudioRoute(CallAudioState.ROUTE_WIRED_OR_EARPIECE); Unit },
        ),
    ) { routes = false }
}

@Composable
private fun BigButton(icon: ImageVector, label: Int, color: Color, onClick: () -> Unit) = Box(
    Modifier.size(72.dp).clip(CircleShape).background(color).clickable(onClick = onClick), contentAlignment = Alignment.Center,
) { Icon(icon, stringResource(label), Modifier.size(34.dp), tint = Color.White) }

@Composable
private fun RowScope.Toggle(icon: ImageVector, label: Int, on: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val color = (if (on) Green else MaterialTheme.colorScheme.onBackground).copy(alpha = if (enabled) 1f else 0.35f)
    Column(
        Modifier.weight(1f).clip(CircleShape).clickable(enabled, onClick = onClick).padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(28.dp), tint = color)
        Text(stringResource(label), Modifier.padding(top = 6.dp), fontSize = 13.sp, color = color)
    }
}
