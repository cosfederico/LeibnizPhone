package com.leibnizphone

import android.Manifest
import android.app.role.RoleManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Without these no call can be checked against the address book. */
private val CALL_PERMISSIONS = arrayOf(
    Manifest.permission.CALL_PHONE, Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG,
)
private val PERMISSIONS = CALL_PERMISSIONS + arrayOf(Manifest.permission.WRITE_CONTACTS, Manifest.permission.WRITE_CALL_LOG)

private const val MEET = "com.google.android.apps.tachyon"

class MainActivity : ComponentActivity() {
    private val stores by lazy { Stores(this) }
    private val resumes = mutableIntStateOf(0)
    /** Number another app asked us to dial, until the keypad takes it. */
    private val requested = mutableStateOf<String?>(null)
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { resumes.intValue++ }
    private val role = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        resumes.intValue++
        // Incoming calls are announced by a notification.
        if (Build.VERSION.SDK_INT >= 33 && isDefaultDialer()) permissions.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            readNumber(intent)
            if (!PERMISSIONS.all { granted(it) }) permissions.launch(PERMISSIONS)
        }
        setContent {
            PhoneTheme { App(stores, resumes.intValue, requested.value, { requested.value = null }, ::dial, ::video, { resumes.intValue++ }, ::requestRole) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readNumber(intent)
    }

    private fun readNumber(intent: Intent) {
        if (intent.action != Intent.ACTION_DIAL && intent.action != Intent.ACTION_VIEW) return
        requested.value = dialable(intent.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart.orEmpty())
    }

    // Reloads contacts and call log after permission prompts, calls and the contact editor.
    override fun onResume() {
        super.onResume()
        resumes.intValue++
    }

    private fun requestRole() =
        role.launch(getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_DIALER))

    /** Every call goes through here: a saved number can only be called from a phonetic match or a swipe, unless turned off in settings. */
    private fun allowed(number: String, phonetic: Boolean): Boolean {
        if (number.isBlank()) return false
        if (!CALL_PERMISSIONS.all { granted(it) }) {
            permissions.launch(CALL_PERMISSIONS)
            return false
        }
        val name = if (phonetic || !stores.settings.flag(PHONETIC_ONLY, true)) null else savedName(this, number)
        if (name != null) toast(getString(R.string.saved_number_blocked, name))
        return name == null
    }

    /** True once the call has been handed to the system. */
    private fun dial(number: String, phonetic: Boolean): Boolean {
        val voicemail = number == VOICEMAIL
        if (voicemail && !granted(Manifest.permission.CALL_PHONE)) permissions.launch(CALL_PERMISSIONS)
        else if (voicemail || allowed(number, phonetic)) {
            launch(Intent(Intent.ACTION_CALL, if (voicemail) Uri.fromParts("voicemail", "", null) else Uri.fromParts("tel", number, null)))
            return true
        }
        return false
    }

    /** Google Meet like the stock app, or the carrier's own video call where Meet is missing. */
    private fun video(number: String) {
        if (!allowed(number, false)) return
        val uri = Uri.fromParts("tel", number, null)
        val meet = Intent("$MEET.action.CALL", uri).setPackage(MEET)
        launch(
            if (meet.resolveActivity(packageManager) != null) meet
            else Intent(Intent.ACTION_CALL, uri)
                .putExtra(TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE, VideoProfile.STATE_BIDIRECTIONAL)
        )
    }
}

const val VOICEMAIL = "voicemail"
const val PHONETIC_ONLY = "phonetic_only"

fun android.content.Context.isDefaultDialer() = getSystemService(TelecomManager::class.java).defaultDialerPackage == packageName

// Dark colors sampled from the stock Samsung Phone app screenshots in references/.
val Green = Color(0xFF10A75F)
val Red = Color(0xFFE5483B)

@Composable
fun PhoneTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme(
        primary = Green, onPrimary = Color.White,
        background = Color(0xFF010101), onBackground = Color.White,
        surface = Color(0xFF171618), onSurface = Color.White,
        onSurfaceVariant = Color(0xFF9E9D9F), // secondary text
        outline = Color(0xFF8B8A8C), // call-type icons, unselected radio
        outlineVariant = Color(0xFF3A393B), // dividers
        surfaceVariant = Color(0xFF474648), // switch off track
        surfaceContainer = Color(0xFF272727), surfaceContainerHigh = Color(0xFF272727), // menu, dialog
        error = Red,
    ) else lightColorScheme(
        primary = Green, onPrimary = Color.White,
        background = Color(0xFFF6F6F6), onBackground = Color.Black,
        surface = Color.White, onSurface = Color.Black,
        onSurfaceVariant = Color(0xFF707070), outline = Color(0xFF8A8A8A), outlineVariant = Color(0xFFE2E2E2),
        surfaceVariant = Color(0xFFC8C8C8), surfaceContainer = Color.White, surfaceContainerHigh = Color.White,
        error = Red,
    )
    // Natural line heights, so spacing matches the measured layout instead of M3's fixed 24sp lines.
    val typography = Typography().run {
        fun TextStyle.phone() = copy(fontFamily = PhoneFont, lineHeight = TextUnit.Unspecified, letterSpacing = 0.sp)
        copy(bodyLarge = bodyLarge.phone(), labelLarge = labelLarge.phone())
    }
    MaterialTheme(colorScheme = colors, typography = typography) {
        CompositionLocalProvider(LocalIndication provides FlatHighlight(colors.onSurface), content = content)
    }
}

enum class Screen {
    Keypad, Recents, Contacts, // tabs
    Search, SearchSettings, Settings, Person, CallInfo, SpeedDial, Blocked, QuickReplies, Tags,
    ContactSettings, Trash, Duplicates, Groups, Group, Favorites, GroupMembers,
}

/** What every screen can ask for. */
class Nav(
    val go: (Screen, String) -> Unit,
    val back: () -> Unit,
    /** Number, and whether it may be called even if saved: found by its phonetic code, or swiped. True if the call was placed. */
    val dial: (String, Boolean) -> Boolean,
    val video: (String) -> Unit,
    val reload: () -> Unit,
    /** Fires when the tab already on screen is tapped again. */
    val toTop: SharedFlow<Unit>,
)

@Composable
fun App(
    stores: Stores, resumes: Int, requested: String?, onRequestTaken: () -> Unit,
    dial: (String, Boolean) -> Boolean, video: (String) -> Unit, reload: () -> Unit, requestRole: () -> Unit,
) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(Screen.Keypad) }
    // Screens opened over the tab, as "Screen/argument".
    var stack by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val number = rememberTextFieldState()
    var contacts by remember { mutableStateOf(emptyList<Contact>()) }
    var people by remember { mutableStateOf(emptyList<Person>()) }
    var calls by remember { mutableStateOf(emptyList<Call>()) }
    var profile by remember { mutableStateOf<Person?>(null) }
    var duplicates by remember { mutableIntStateOf(0) }
    val saved = rememberSaveableStateHolder()

    LaunchedEffect(resumes) {
        avatars.evictAll()
        launch { people = withContext(Dispatchers.IO) { loadPeople(context, stores.settings.flag("by_surname", false)) } }
        launch { profile = withContext(Dispatchers.IO) { loadProfile(context) } }
        contacts = withContext(Dispatchers.IO) { loadContacts(context) }
        calls = withContext(Dispatchers.IO) { loadCalls(context, contacts) }
    }
    LaunchedEffect(people, contacts) {
        duplicates = withContext(Dispatchers.Default) { duplicatesOf(people, contacts).let { it.sameName + it.sameNumber }.sumOf { it.size } }
    }
    LaunchedEffect(requested) {
        if (requested == null) return@LaunchedEffect
        number.setTextAndPlaceCursorAtEnd(requested)
        tab = Screen.Keypad
        stack = arrayListOf()
        onRequestTaken()
    }
    fun back() {
        // Forgets the page, so that it starts clean the next time it's opened.
        stack.lastOrNull()?.let { saved.removeState(pageKey(stack)) }
        stack = ArrayList(stack.dropLast(1))
    }
    BackHandler(stack.isNotEmpty() || tab != Screen.Keypad) { if (stack.isNotEmpty()) back() else tab = Screen.Keypad }

    val toTop = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
    val nav = remember(dial, video, reload) {
        Nav({ screen, arg -> "$screen/$arg".let { if (it != stack.lastOrNull()) stack = ArrayList(stack + it) } }, ::back, dial, video, reload, toTop)
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        AnimatedContent(
            stack, Modifier.fillMaxSize(), contentKey = ::pageKey,
            // A new page comes in from the right, over the old one moving away more slowly; going back is the reverse.
            transitionSpec = {
                val time = tween<IntOffset>(400, easing = PageEasing)
                val shade = tween<Float>(400, easing = PageEasing)
                val transform = if (targetState.size > initialState.size)
                    slideInHorizontally(time) { it } togetherWith slideOutHorizontally(time) { -it * 3 / 10 } + fadeOut(shade, 0.8f)
                else slideInHorizontally(time) { -it * 3 / 10 } + fadeIn(shade, 0.8f) togetherWith slideOutHorizontally(time) { it }
                transform.apply { targetContentZIndex = targetState.size.toFloat() } using null
            },
        ) { pages ->
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding()) {
                val top = pages.lastOrNull()
                val arg = top?.substringAfter('/').orEmpty()
                Box(Modifier.weight(1f)) {
                    // Keeps scroll position and input of a screen while another one covers it.
                    saved.SaveableStateProvider(if (top == null) tab.name else pageKey(pages)) {
                        when (top?.let { Screen.valueOf(it.substringBefore('/')) } ?: tab) {
                            Screen.Keypad -> DialerScreen(number, contacts, calls, stores, nav)
                            Screen.Recents -> RecentsScreen(calls, contacts, stores, nav)
                            Screen.Contacts -> ContactsScreen(people, contacts, profile, duplicates, stores, nav)
                            Screen.Search -> SearchScreen(people, contacts, calls, stores, nav)
                            Screen.SearchSettings -> SearchSettingsScreen(stores, nav)
                            Screen.Settings -> SettingsScreen(stores, nav, resumes, requestRole)
                            Screen.Person -> PersonScreen(arg, resumes, calls, stores, nav)
                            Screen.CallInfo -> CallInfoScreen(arg, calls, stores, nav)
                            Screen.SpeedDial -> SpeedDialScreen(arg, contacts, stores, nav)
                            Screen.Blocked -> BlockedScreen(stores, nav)
                            Screen.QuickReplies -> QuickRepliesScreen(stores, nav)
                            Screen.Tags -> TagsScreen(stores, nav)
                            Screen.ContactSettings -> ContactSettingsScreen(people, stores, nav)
                            Screen.Trash -> TrashScreen(nav)
                            Screen.Duplicates -> DuplicatesScreen(people, contacts, nav)
                            Screen.Groups -> GroupsScreen(resumes, nav)
                            Screen.Group -> GroupScreen(arg, resumes, people, contacts, nav)
                            Screen.Favorites -> FavoritesPicker(people, nav)
                            Screen.GroupMembers -> GroupMembersPicker(arg, people, nav)
                        }
                    }
                }
                // Like the stock app, the tabs give way to the number being typed.
                if (top == null) Box(Modifier.fillMaxWidth().height(56.dp)) {
                    KeypadFade(tab != Screen.Keypad || number.text.isEmpty()) {
                        Row(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                            for ((target, icon, label) in listOf(
                                Triple(Screen.Keypad, R.drawable.ic_tab_keypad, R.string.keypad),
                                Triple(Screen.Recents, if (tab == Screen.Recents) R.drawable.ic_tab_recents_on else R.drawable.ic_tab_recents, R.string.recents),
                                Triple(Screen.Contacts, if (tab == Screen.Contacts) R.drawable.ic_tab_contacts_on else R.drawable.ic_tab_contacts, R.string.contacts),
                            )) NavItem(icon(icon), stringResource(label), tab == target) { if (tab == target) toTop.tryEmit(Unit) else tab = target }
                        }
                    }
                }
            }
        }
    }
}

private val PageEasing = CubicBezierEasing(0.22f, 0.25f, 0f, 1f)

private fun pageKey(stack: List<String>) = if (stack.isEmpty()) "tabs" else "${stack.size}:${stack.last()}"

/** What appears and goes away around the keypad as a number is typed. */
@Composable
fun KeypadFade(visible: Boolean, content: @Composable () -> Unit) =
    AnimatedVisibility(visible, enter = fadeIn(tween(500)), exit = fadeOut(tween(500))) { content() }

@Composable
private fun RowScope.NavItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val color = if (selected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant
    val touches = remember { MutableInteractionSource() }
    val light = remember { Animatable(0f) }
    val scale = remember { Animatable(1f) }
    LaunchedEffect(touches) {
        touches.interactions.filterIsInstance<PressInteraction>().collectLatest {
            if (it is PressInteraction.Press) {
                launch { scale.snapTo(0.86f); scale.animateTo(1f, tween(220)) }
                light.animateTo(1f, tween(130))
            } else {
                // A quick tap still grows to full size before fading.
                launch { scale.animateTo(1f, tween(180)) }
                light.animateTo(1f, tween(90))
                light.animateTo(0f, tween(350))
            }
        }
    }
    val pill = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.165f)
    Box(
        Modifier.weight(1f).fillMaxHeight().selectable(selected, touches, indication = null, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.TopCenter,
    ) {
        // Heights measured on the stock app.
        Box(
            Modifier.padding(top = 2.dp).fillMaxWidth().height(48.dp).graphicsLayer {
                alpha = light.value
                scaleX = scale.value
                scaleY = scale.value
            }.background(pill, RoundedCornerShape(13.dp))
        )
        Icon(icon, null, Modifier.padding(top = 5.9.dp), tint = color)
        Text(label, Modifier.baselineAt(41.4.dp), color = color, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
    }
}
