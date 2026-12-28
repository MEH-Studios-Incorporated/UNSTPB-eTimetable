// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

package net.mehstudios.etimetable.android.ui

import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.mehstudios.etimetable.android.R
import net.mehstudios.etimetable.android.data.ActionResult
import net.mehstudios.etimetable.android.data.AnnouncementAlert
import net.mehstudios.etimetable.android.data.AppContainer
import net.mehstudios.etimetable.android.data.AppState
import net.mehstudios.etimetable.android.data.Push
import net.mehstudios.etimetable.android.ui.announcements.AnnouncementScreen
import net.mehstudios.etimetable.android.ui.announcements.AnnouncementsScreen
import net.mehstudios.etimetable.android.ui.components.AnnouncementPopup
import net.mehstudios.etimetable.android.ui.components.EtIcons
import net.mehstudios.etimetable.android.ui.components.OfflineBar
import net.mehstudios.etimetable.android.ui.components.PostInteractionCallbacks
import net.mehstudios.etimetable.android.ui.components.UpdateBar
import net.mehstudios.etimetable.android.ui.components.WeekBadge
import net.mehstudios.etimetable.android.ui.components.appLanguage
import net.mehstudios.etimetable.android.ui.events.EventScreen
import net.mehstudios.etimetable.android.ui.events.EventsScreen
import net.mehstudios.etimetable.android.ui.onboarding.NotificationsStep
import net.mehstudios.etimetable.android.ui.onboarding.OnboardingScreen
import net.mehstudios.etimetable.android.ui.professors.ProfessorScreen
import net.mehstudios.etimetable.android.ui.professors.ProfessorsScreen
import net.mehstudios.etimetable.android.ui.profile.ProfileScreen
import net.mehstudios.etimetable.android.ui.signin.SignInScreen
import net.mehstudios.etimetable.android.ui.subjects.SubjectScreen
import net.mehstudios.etimetable.android.ui.subjects.SubjectsScreen
import net.mehstudios.etimetable.android.ui.theme.ButtonShape
import net.mehstudios.etimetable.android.ui.timetable.LocalChangeNotes
import net.mehstudios.etimetable.android.ui.timetable.TimetableScreen
import net.mehstudios.etimetable.api.TimetableReportRequest
import net.mehstudios.etimetable.model.Profile
import net.mehstudios.etimetable.schedule.StudentTimetable
import net.mehstudios.etimetable.schedule.facultyNow
import net.mehstudios.etimetable.schedule.shownAt
import kotlin.time.Clock

private enum class Phase { LOADING, SIGN_IN, WAITING, ONBOARDING, NOTIFICATIONS, MAIN }

private enum class Tab { TIMETABLE, SUBJECTS, PROFESSORS, ANNOUNCEMENTS, EVENTS }

/**
 * Picks the screen from the app state: sign-in, waiting for data, onboarding or the app
 * itself. [openAnnouncement] and [openEvent] come from a tapped notification; [onOpened] says
 * the main screen has taken it.
 */
@Composable
fun EtRoot(
    container: AppContainer,
    openAnnouncement: String? = null,
    openEvent: String? = null,
    onOpened: () -> Unit = {},
) {
    val repository = container.repository
    val context = LocalContext.current
    // null until read from the preferences, off the main thread; saved, so a rotation or a
    // language change does not go through the empty loading frame again
    var askForPush by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val state by repository.state.collectAsStateWithLifecycle()
    val online by container.connectivity.online.collectAsStateWithLifecycle()
    val tooOld by container.address.tooOld.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var editingEnrollment by rememberSaveable { mutableStateOf(false) }
    // leaving the group page without saving goes back to the profile it was opened from
    var backToProfile by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (askForPush == null) askForPush = withContext(Dispatchers.IO) { Push.shouldAsk(context) }
        repository.load()
        repository.refresh()
    }
    // coming back online refreshes at once instead of waiting for the next periodic sync
    LaunchedEffect(online) { if (online && state.loaded) repository.refresh() }
    // the server keeps the student's language for notifications; follow the app's
    val language = appLanguage()
    LaunchedEffect(state.profile, language) {
        val profile = state.profile ?: return@LaunchedEffect
        if (state.signedIn && profile.enrollment != null && profile.language != language) {
            repository.saveProfile(profile.copy(language = language))
        }
    }

    val phase = when {
        !state.loaded || askForPush == null -> Phase.LOADING
        !state.signedIn -> Phase.SIGN_IN
        state.dataset == null -> Phase.WAITING
        state.profile?.enrollment == null || editingEnrollment -> Phase.ONBOARDING
        askForPush == true -> Phase.NOTIFICATIONS
        else -> Phase.MAIN
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 600.dp
            AnimatedContent(
                targetState = phase,
                transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(200)) },
                label = "phase",
            ) { current ->
                when (current) {
                    Phase.LOADING -> Box(Modifier.fillMaxSize())
                    Phase.SIGN_IN -> {
                        val passwordResetEnabled by container.address.passwordResetEnabled.collectAsStateWithLifecycle()
                        LaunchedEffect(Unit) {
                            runCatching { withContext(Dispatchers.IO) { container.address.refreshCapabilities() } }
                        }
                        NarrowCentered(wide) {
                            SignInScreen(
                                signIn = repository::signIn,
                                signUp = repository::signUp,
                                passwordResetEnabled = passwordResetEnabled,
                                refreshPasswordReset = {
                                    runCatching {
                                        withContext(Dispatchers.IO) { container.address.refreshCapabilities() }
                                    }.getOrNull()
                                },
                                requestPasswordReset = repository::requestPasswordReset,
                                confirmPasswordReset = repository::confirmPasswordReset,
                            )
                        }
                    }
                    Phase.WAITING -> NarrowCentered(wide) {
                        WaitingForData(state, online, retry = {
                            scope.launch { repository.refresh() }
                        }, signOut = { scope.launch { repository.signOut() } })
                    }
                    Phase.ONBOARDING -> state.dataset?.let { dataset ->
                        NarrowCentered(wide) {
                            OnboardingScreen(
                                dataset = dataset,
                                profile = state.profile,
                                save = { profile ->
                                    repository.saveProfile(profile).also {
                                        if (it == ActionResult.Done ||
                                            it == ActionResult.SavedOffline
                                        ) {
                                            editingEnrollment = false
                                        }
                                    }
                                },
                                onCancel = if (state.profile?.enrollment != null) {
                                    {
                                        backToProfile = true
                                        editingEnrollment = false
                                    }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                    // Push.shouldAsk is false below Android 13, which has no such permission
                    Phase.NOTIFICATIONS -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        NarrowCentered(wide) {
                            NotificationsStep {
                                askForPush = false
                                scope.launch {
                                    withContext(Dispatchers.IO) { Push.markAsked(context) }
                                    // a token Firebase made while the step was open reaches the server now
                                    repository.registerPush()
                                }
                            }
                        }
                    }
                    Phase.MAIN -> {
                        // collected only here, so the bar is offered only while this screen shows
                        val alert by container.alerts.current.collectAsStateWithLifecycle()
                        val interactions = remember(repository) {
                            PostInteractionCallbacks(
                                loadPoll = repository::pollState,
                                votePoll = repository::votePoll,
                                loadForm = repository::formSubmission,
                                submitForm = repository::submitForm,
                                loadFormDraft = repository::formDraft,
                                saveFormDraft = repository::saveFormDraft,
                            )
                        }
                        MainScreen(
                            state = state,
                            wide = wide,
                            openAnnouncement = openAnnouncement,
                            openEvent = openEvent,
                            onAnnouncementOpened = onOpened,
                            openProfile = backToProfile,
                            onProfileOpened = { backToProfile = false },
                            alert = alert,
                            onAlertDone = container.alerts::dismiss,
                            online = online,
                            tooOld = tooOld,
                            onUpdate = {
                                val page = container.address.current.trimEnd('/') + "/"
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, page.toUri())) }
                            },
                            onChangeEnrollment = { editingEnrollment = true },
                            onSyncNow = { scope.launch { repository.refresh() } },
                            refresh = { repository.refresh() },
                            onSignOut = { scope.launch { repository.signOut() } },
                            deleteAccount = repository::deleteAccount,
                            markRead = { id -> scope.launch { repository.markRead(id) } },
                            markAllRead = { scope.launch { repository.markAllRead() } },
                            saveProfile = repository::saveProfile,
                            reportProblem = repository::reportTimetableProblem,
                            interactions = interactions,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NarrowCentered(enabled: Boolean, content: @Composable () -> Unit) {
    if (!enabled) {
        content()
    } else {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 600.dp).fillMaxSize()) { content() }
        }
    }
}

@Composable
private fun WaitingForData(state: AppState, online: Boolean, retry: () -> Unit, signOut: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(
                when {
                    state.noSemester -> R.string.no_semester
                    !online || state.lastSyncFailed -> R.string.error_no_connection
                    else -> R.string.offline_never
                },
            ),
            style = MaterialTheme.typography.bodyLarge,
        )
        Button(shape = ButtonShape, onClick = retry, enabled = !state.syncing) { Text(stringResource(R.string.retry)) }
        OutlinedButton(shape = ButtonShape, onClick = signOut) { Text(stringResource(R.string.sign_out)) }
    }
}

/** Where the main screen is: a tab, or the profile, an announcement, an event, a subject or a professor over it. */
private data class Place(
    val tab: Tab,
    val profile: Boolean = false,
    val announcementId: String? = null,
    val professorId: String? = null,
    val subjectId: String? = null,
    val eventId: String? = null,
) {
    val overlay get() = profile || announcementId != null || professorId != null || subjectId != null || eventId != null
}

@Composable
private fun MainScreen(
    state: AppState,
    wide: Boolean,
    openAnnouncement: String?,
    openEvent: String?,
    onAnnouncementOpened: () -> Unit,
    openProfile: Boolean,
    onProfileOpened: () -> Unit,
    alert: AnnouncementAlert?,
    onAlertDone: (AnnouncementAlert) -> Unit,
    online: Boolean,
    tooOld: Boolean,
    onUpdate: () -> Unit,
    onChangeEnrollment: () -> Unit,
    onSyncNow: () -> Unit,
    /** A sync the screen waits for, from pull-to-refresh. */
    refresh: suspend () -> Unit,
    onSignOut: () -> Unit,
    deleteAccount: suspend () -> ActionResult,
    markRead: (String) -> Unit,
    markAllRead: () -> Unit,
    saveProfile: suspend (Profile) -> ActionResult,
    reportProblem: suspend (TimetableReportRequest) -> ActionResult,
    interactions: PostInteractionCallbacks,
) {
    val dataset = state.dataset ?: return
    val profile = state.profile ?: return
    var tab by rememberSaveable { mutableStateOf(Tab.TIMETABLE) }
    var showProfile by rememberSaveable { mutableStateOf(openProfile) }
    LaunchedEffect(Unit) { if (openProfile) onProfileOpened() }
    var announcementId by rememberSaveable { mutableStateOf<String?>(null) }
    // asked for by a notification or the in-app bar before the sync has brought it
    var pendingAnnouncement by rememberSaveable { mutableStateOf<String?>(null) }
    var professorId by rememberSaveable { mutableStateOf<String?>(null) }
    var subjectId by rememberSaveable { mutableStateOf<String?>(null) }
    var eventId by rememberSaveable { mutableStateOf<String?>(null) }
    // asked for by a notification before the sync has brought it
    var pendingEvent by rememberSaveable { mutableStateOf<String?>(null) }
    // only an announcement that is on the phone counts as open, so the tabs and the tab bar
    // never wait under an announcement page that has nothing to show
    val shownAnnouncement = announcementId?.takeIf { id -> state.announcements.any { it.announcement.id == id } }
    val shownEvent = eventId?.let { id -> state.events.firstOrNull { it.id == id } }
    val place = Place(tab, showProfile, shownAnnouncement, professorId, subjectId, shownEvent?.id)
    // changes once a minute, on the minute, so "1 h 36 rămase" and the time line keep up
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val now by produceState(Clock.System.facultyNow(), lifecycle) {
        // a delay stands still while the phone sleeps, so coming back to the app reads the clock again
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val at = Clock.System.facultyNow()
                value = at
                delay(60_000L - (at.second * 1000L + at.nanosecond / 1_000_000))
            }
        }
    }
    val timetable = remember(dataset, profile) { StudentTimetable(dataset, profile) }
    val shownChanges = remember(state.changes, dataset, timetable, now) {
        state.changes.shownAt(now, dataset, timetable.calendar)
    }
    // each tab keeps its state (the day shown, day or week, a search) while a page sits over it;
    // the pages over a tab start fresh every time they open
    val tabs = rememberSaveableStateHolder()
    val unread = state.announcements.count { !it.read }
    val actions: @Composable () -> Unit = {
        WeekBadge(timetable.calendar, now.date)
        Avatar(initials(state)) { showProfile = true }
    }

    // the announcements tab, with nothing open over it
    fun showAnnouncements() {
        tab = Tab.ANNOUNCEMENTS
        showProfile = false
        professorId = null
        subjectId = null
        eventId = null
        pendingEvent = null
        announcementId = null
        pendingAnnouncement = null
    }

    fun showAnnouncement(id: String) {
        showAnnouncements()
        pendingAnnouncement = id
    }

    fun selectTab(selected: Tab) {
        tab = selected
        if (wide) {
            // on a tablet every tab shares these, so one tab's open page must not cover the next
            showProfile = false
            subjectId = null
            professorId = null
        }
        pendingAnnouncement = null
        pendingEvent = null
    }

    // a tapped event notification: the Events tab, then the event once the sync has it
    LaunchedEffect(openEvent) {
        val id = openEvent ?: return@LaunchedEffect
        showAnnouncements()
        tab = Tab.EVENTS
        pendingEvent = id
        onAnnouncementOpened()
    }
    LaunchedEffect(pendingEvent, state.events) {
        val id = pendingEvent ?: return@LaunchedEffect
        if (state.events.any { it.id == id }) {
            eventId = id
            pendingEvent = null
        }
    }
    // a tapped notification
    LaunchedEffect(openAnnouncement) {
        val id = openAnnouncement ?: return@LaunchedEffect
        showAnnouncement(id)
        onAnnouncementOpened()
    }
    // any page the student opens while waiting wins over the announcement still on its way
    val otherPageOpen = tab != Tab.ANNOUNCEMENTS ||
        showProfile ||
        professorId != null ||
        subjectId != null ||
        announcementId != null ||
        eventId != null
    LaunchedEffect(otherPageOpen) { if (otherPageOpen) pendingAnnouncement = null }
    // opens the announcement once it is on the phone; until then its tab shows
    LaunchedEffect(pendingAnnouncement, state.announcements) {
        val id = pendingAnnouncement ?: return@LaunchedEffect
        if (state.announcements.any { it.announcement.id == id }) {
            announcementId = id
            pendingAnnouncement = null
        }
    }

    val wideHasBackTarget = showProfile ||
        when (tab) {
            Tab.TIMETABLE -> professorId != null || subjectId != null
            Tab.SUBJECTS -> subjectId != null
            Tab.PROFESSORS -> professorId != null
            Tab.ANNOUNCEMENTS -> shownAnnouncement != null
            Tab.EVENTS -> shownEvent != null
        }

    BackHandler(enabled = if (wide) wideHasBackTarget else place.overlay) {
        if (wide) {
            when {
                showProfile -> showProfile = false
                tab == Tab.TIMETABLE && professorId != null -> professorId = null
                tab == Tab.TIMETABLE && subjectId != null -> subjectId = null
                tab == Tab.SUBJECTS -> subjectId = null
                tab == Tab.PROFESSORS -> professorId = null
                tab == Tab.ANNOUNCEMENTS -> announcementId = null
                tab == Tab.EVENTS -> eventId = null
            }
        } else {
            when {
                professorId != null -> professorId = null
                subjectId != null -> subjectId = null
                shownEvent != null -> eventId = null
                shownAnnouncement != null -> announcementId = null
                else -> showProfile = false
            }
        }
    }

    val scaffoldContent: @Composable () -> Unit = {
        Scaffold(
            // Scaffold puts this slot just above the tab bar
            snackbarHost = {
                AnnouncementPopup(
                    alert = alert,
                    onOpen = {
                        onAlertDone(it)
                        if (it.single) showAnnouncement(it.ids.first()) else showAnnouncements()
                    },
                    onDismiss = onAlertDone,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                )
            },
            topBar = {
                // the update bar pads itself under the status bar; the offline bar sits below it
                Column(if (tooOld) Modifier else Modifier.statusBarsPadding()) {
                    if (tooOld) UpdateBar(onUpdate)
                    AnimatedVisibility(
                        visible = !online || state.lastSyncFailed || state.partsFailed.isNotEmpty(),
                        enter = slideInVertically() + fadeIn(),
                        exit =
                        slideOutVertically() + fadeOut(),
                    ) {
                        OfflineBar(
                            state.checkedAt,
                            serverDown = online,
                            partsFailed = if (online && !state.lastSyncFailed) state.partsFailed else emptySet(),
                        )
                    }
                }
            },
            bottomBar = {
                AnimatedVisibility(
                    visible = !wide && !place.overlay,
                    enter = slideInVertically { it } + fadeIn(),
                    exit =
                    slideOutVertically { it } + fadeOut(),
                ) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        NavigationBarItem(
                            selected = tab == Tab.TIMETABLE,
                            onClick = { selectTab(Tab.TIMETABLE) },
                            icon = { Icon(EtIcons.Calendar, contentDescription = null) },
                            label = { TabLabel(stringResource(R.string.tab_timetable)) },
                        )
                        NavigationBarItem(
                            selected = tab == Tab.SUBJECTS,
                            onClick = { selectTab(Tab.SUBJECTS) },
                            icon = { Icon(EtIcons.Book, contentDescription = null) },
                            label = { TabLabel(stringResource(R.string.tab_subjects)) },
                        )
                        NavigationBarItem(
                            selected = tab == Tab.PROFESSORS,
                            onClick = { selectTab(Tab.PROFESSORS) },
                            icon = { Icon(EtIcons.Search, contentDescription = null) },
                            label = { TabLabel(stringResource(R.string.tab_professors)) },
                        )
                        NavigationBarItem(
                            selected = tab == Tab.ANNOUNCEMENTS,
                            onClick = { selectTab(Tab.ANNOUNCEMENTS) },
                            icon = { UnreadBellIcon(unread) },
                            label = { TabLabel(stringResource(R.string.tab_announcements_short)) },
                        )
                        NavigationBarItem(
                            selected = tab == Tab.EVENTS,
                            onClick = { selectTab(Tab.EVENTS) },
                            icon = { Icon(EtIcons.Ticket, contentDescription = null) },
                            label = { TabLabel(stringResource(R.string.tab_events)) },
                        )
                    }
                }
            },
        ) { padding ->
            if (wide) {
                Surface(Modifier.fillMaxSize().padding(padding), color = MaterialTheme.colorScheme.background) {
                    CompositionLocalProvider(LocalChangeNotes provides shownChanges) {
                        val opened = shownAnnouncement?.let { id ->
                            state.announcements.firstOrNull { it.announcement.id == id }
                        }
                        when {
                            showProfile -> NarrowCentered(true) {
                                ProfileScreen(
                                    state,
                                    onBack = { showProfile = false },
                                    onChangeEnrollment,
                                    onSyncNow,
                                    onSignOut,
                                    deleteAccount,
                                )
                            }
                            tab == Tab.TIMETABLE && professorId != null -> Box(
                                Modifier.fillMaxSize(),
                                contentAlignment = Alignment.TopCenter,
                            ) {
                                Box(Modifier.widthIn(max = 840.dp).fillMaxSize()) {
                                    ProfessorScreen(
                                        dataset,
                                        timetable.calendar,
                                        professorId!!,
                                        now,
                                        onBack = { professorId = null },
                                    )
                                }
                            }
                            tab == Tab.TIMETABLE && subjectId != null -> Box(
                                Modifier.fillMaxSize(),
                                contentAlignment = Alignment.TopCenter,
                            ) {
                                Box(Modifier.widthIn(max = 840.dp).fillMaxSize()) {
                                    SubjectScreen(
                                        dataset,
                                        timetable,
                                        subjectId!!,
                                        now,
                                        saveProfile,
                                        onBack = { subjectId = null },
                                    )
                                }
                            }
                            tab == Tab.TIMETABLE -> Box(
                                Modifier.fillMaxSize(),
                                contentAlignment = Alignment.TopCenter,
                            ) {
                                Box(Modifier.widthIn(max = 1200.dp).fillMaxSize()) {
                                    tabs.SaveableStateProvider(Tab.TIMETABLE.name) {
                                        TimetableScreen(
                                            dataset,
                                            timetable,
                                            now,
                                            actions,
                                            openProfessor = { professorId = it },
                                            openSubject = { subjectId = it },
                                            reportProblem = reportProblem,
                                            refresh = refresh,
                                        )
                                    }
                                }
                            }
                            else -> Row(Modifier.fillMaxSize()) {
                                Box(Modifier.weight(0.42f).fillMaxHeight()) {
                                    tabs.SaveableStateProvider(tab.name) {
                                        when (tab) {
                                            Tab.SUBJECTS -> SubjectsScreen(dataset, timetable, actions) {
                                                subjectId = it
                                            }
                                            Tab.PROFESSORS -> ProfessorsScreen(
                                                dataset,
                                                timetable.calendar,
                                                now,
                                                actions,
                                            ) {
                                                professorId = it
                                            }
                                            Tab.ANNOUNCEMENTS -> AnnouncementsScreen(
                                                state.announcements,
                                                now.date,
                                                actions,
                                                markAllRead,
                                                refresh,
                                            ) { announcementId = it }
                                            Tab.EVENTS -> EventsScreen(
                                                state.events,
                                                Clock.System.now(),
                                                state.checkedAt,
                                                actions,
                                                refresh,
                                            ) { eventId = it }
                                            Tab.TIMETABLE -> Unit
                                        }
                                    }
                                }
                                VerticalDivider()
                                Box(Modifier.weight(0.58f).fillMaxHeight()) {
                                    when (tab) {
                                        Tab.SUBJECTS -> if (subjectId != null) {
                                            SubjectScreen(
                                                dataset,
                                                timetable,
                                                subjectId!!,
                                                now,
                                                saveProfile,
                                                onBack = { subjectId = null },
                                            )
                                        } else {
                                            DetailPlaceholder(R.string.tablet_select_subject)
                                        }
                                        Tab.PROFESSORS -> if (professorId != null) {
                                            ProfessorScreen(
                                                dataset,
                                                timetable.calendar,
                                                professorId!!,
                                                now,
                                                onBack = { professorId = null },
                                            )
                                        } else {
                                            DetailPlaceholder(R.string.tablet_select_professor)
                                        }
                                        Tab.ANNOUNCEMENTS -> if (opened != null) {
                                            AnnouncementScreen(
                                                opened.announcement,
                                                interactions,
                                                markRead = { markRead(opened.announcement.id) },
                                                onBack = { announcementId = null },
                                            )
                                        } else {
                                            DetailPlaceholder(R.string.tablet_select_announcement)
                                        }
                                        Tab.EVENTS -> if (shownEvent != null) {
                                            EventScreen(shownEvent, interactions) { eventId = null }
                                        } else {
                                            DetailPlaceholder(R.string.tablet_select_event)
                                        }
                                        Tab.TIMETABLE -> Unit
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                AnimatedContent(
                    targetState = place,
                    transitionSpec = {
                        when {
                            // opening a page over a tab slides it in from the right, going back the other way
                            targetState.overlay && !initialState.overlay ->
                                (slideInHorizontally(tween(250)) { it / 3 } + fadeIn(tween(250))) togetherWith
                                    fadeOut(tween(150))
                            !targetState.overlay && initialState.overlay ->
                                fadeIn(tween(200)) togetherWith
                                    (slideOutHorizontally(tween(250)) { it / 3 } + fadeOut(tween(200)))
                            else -> fadeIn(tween(200)) togetherWith fadeOut(tween(150))
                        }
                    },
                    // the saved state of a page is kept under this key: an enum's hash, and so a
                    // Place's, is another one after Android has ended the app in the background
                    contentKey = { it.toString() },
                    label = "place",
                    modifier = Modifier.fillMaxSize().padding(padding),
                ) { target ->
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        CompositionLocalProvider(LocalChangeNotes provides shownChanges) {
                            val opened = target.announcementId?.let { id ->
                                state.announcements.firstOrNull {
                                    it.announcement.id ==
                                        id
                                }
                            }
                            when {
                                target.professorId != null -> ProfessorScreen(
                                    dataset,
                                    timetable.calendar,
                                    target.professorId,
                                    now,
                                    onBack = { professorId = null },
                                )
                                target.subjectId != null -> SubjectScreen(
                                    dataset,
                                    timetable,
                                    target.subjectId,
                                    now,
                                    saveProfile,
                                    onBack = { subjectId = null },
                                )
                                // like an announcement below, a vanished event draws nothing
                                target.eventId != null -> state.events.firstOrNull { it.id == target.eventId }?.let {
                                    EventScreen(it, interactions) { eventId = null }
                                }
                                // an announcement gone from the phone while its page leaves draws nothing:
                                // falling through to the tabs would use their state key twice
                                target.announcementId != null -> if (opened != null) {
                                    AnnouncementScreen(
                                        opened.announcement,
                                        interactions,
                                        markRead = { markRead(opened.announcement.id) },
                                        onBack = { announcementId = null },
                                    )
                                }
                                target.profile -> ProfileScreen(state, onBack = {
                                    showProfile = false
                                }, onChangeEnrollment, onSyncNow, onSignOut, deleteAccount)
                                else -> tabs.SaveableStateProvider(target.tab.name) {
                                    when (target.tab) {
                                        Tab.TIMETABLE -> TimetableScreen(
                                            dataset,
                                            timetable,
                                            now,
                                            actions,
                                            openProfessor = { professorId = it },
                                            openSubject = { subjectId = it },
                                            reportProblem = reportProblem,
                                            refresh = refresh,
                                        )
                                        Tab.SUBJECTS -> SubjectsScreen(dataset, timetable, actions) { subjectId = it }
                                        Tab.PROFESSORS -> ProfessorsScreen(dataset, timetable.calendar, now, actions) {
                                            professorId =
                                                it
                                        }
                                        Tab.ANNOUNCEMENTS -> AnnouncementsScreen(
                                            state.announcements,
                                            now.date,
                                            actions,
                                            markAllRead,
                                            refresh,
                                        ) {
                                            announcementId = it
                                        }
                                        Tab.EVENTS -> EventsScreen(
                                            state.events,
                                            Clock.System.now(),
                                            state.checkedAt,
                                            actions,
                                            refresh,
                                        ) { eventId = it }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (wide) {
        Row(Modifier.fillMaxSize()) {
            NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                Spacer(Modifier.height(12.dp))
                NavigationRailItem(
                    selected = tab == Tab.TIMETABLE && !showProfile,
                    onClick = { selectTab(Tab.TIMETABLE) },
                    icon = { Icon(EtIcons.Calendar, contentDescription = null) },
                    label = { TabLabel(stringResource(R.string.tab_timetable)) },
                )
                NavigationRailItem(
                    selected = tab == Tab.SUBJECTS && !showProfile,
                    onClick = { selectTab(Tab.SUBJECTS) },
                    icon = { Icon(EtIcons.Book, contentDescription = null) },
                    label = { TabLabel(stringResource(R.string.tab_subjects)) },
                )
                NavigationRailItem(
                    selected = tab == Tab.PROFESSORS && !showProfile,
                    onClick = { selectTab(Tab.PROFESSORS) },
                    icon = { Icon(EtIcons.Search, contentDescription = null) },
                    label = { TabLabel(stringResource(R.string.tab_professors)) },
                )
                NavigationRailItem(
                    selected = tab == Tab.ANNOUNCEMENTS && !showProfile,
                    onClick = { selectTab(Tab.ANNOUNCEMENTS) },
                    icon = { UnreadBellIcon(unread) },
                    label = { TabLabel(stringResource(R.string.tab_announcements_short)) },
                )
                NavigationRailItem(
                    selected = tab == Tab.EVENTS && !showProfile,
                    onClick = { selectTab(Tab.EVENTS) },
                    icon = { Icon(EtIcons.Ticket, contentDescription = null) },
                    label = { TabLabel(stringResource(R.string.tab_events)) },
                )
            }
            VerticalDivider()
            Box(Modifier.weight(1f).fillMaxHeight()) { scaffoldContent() }
        }
    } else {
        scaffoldContent()
    }
}

@Composable
private fun UnreadBellIcon(unread: Int) {
    val unreadText = pluralStringResource(R.plurals.announcements_unread_count, unread, unread)
    BadgedBox(badge = {
        if (unread > 0) {
            Badge(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.semantics { contentDescription = unreadText },
            ) {
                Text(if (unread > 99) "99+" else unread.toString())
            }
        }
    }) {
        Icon(EtIcons.Bell, contentDescription = null)
    }
}

@Composable
private fun DetailPlaceholder(textRes: Int) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(
            stringResource(textRes),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Avatar(initials: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.size(44.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(initials, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
        }
    }
}

private fun initials(state: AppState): String {
    val profile = state.profile
    val letters = listOfNotNull(profile?.firstName?.firstOrNull(), profile?.lastName?.firstOrNull())
        .ifEmpty { listOfNotNull(state.email?.firstOrNull()) }
    return letters.joinToString("").uppercase()
}

/**
 * A tab label on one line. It keeps the label size and only shrinks when a long label
 * ("Announcements") does not fit a fifth of a narrow phone.
 */
@Composable
private fun TabLabel(text: String) {
    val size = MaterialTheme.typography.labelMedium.fontSize
    // sp grows with the phone's font size, and so would the smallest size
    val least = (10 / LocalDensity.current.fontScale.coerceAtLeast(1f)).sp
    Text(text, maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = least, maxFontSize = size))
}
