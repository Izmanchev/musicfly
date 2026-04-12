package org.fossify.musicplayer.activities

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.net.Uri
import org.fossify.musicplayer.models.Track

import org.fossify.musicplayer.helpers.RecentTrack
import org.fossify.musicplayer.helpers.TRACK          // константа для Intent

import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.airbnb.lottie.LottieAnimationView
import android.os.Bundle
import android.widget.Toast
import androidx.viewpager.widget.ViewPager
import me.grantland.widget.AutofitHelper
import org.fossify.musicplayer.BuildConfig
import org.fossify.commons.databinding.BottomTablayoutItemBinding
import org.fossify.commons.dialogs.FilePickerDialog
import org.fossify.commons.dialogs.RadioGroupDialog
import org.fossify.commons.extensions.*
import org.fossify.commons.helpers.*
import org.fossify.commons.models.FAQItem
import org.fossify.commons.models.RadioItem
import org.fossify.commons.models.Release
import org.fossify.musicplayer.R
import org.fossify.musicplayer.adapters.ViewPagerAdapter
import org.fossify.musicplayer.databinding.ActivityMainBinding
import org.fossify.musicplayer.dialogs.NewPlaylistDialog
import org.fossify.musicplayer.dialogs.SelectPlaylistDialog
import org.fossify.musicplayer.dialogs.SleepTimerCustomDialog
import org.fossify.musicplayer.extensions.*
import org.fossify.musicplayer.helpers.*
import org.fossify.musicplayer.helpers.M3uImporter.ImportResult
import org.fossify.musicplayer.models.Events
import org.fossify.musicplayer.playback.CustomCommands
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode
import java.io.FileOutputStream

class MainActivity : SimpleMusicActivity() {
    private lateinit var recentTracksManager: RecentTracksManager
    private val PICK_IMPORT_SOURCE_INTENT = 1

    private var bus: EventBus? = null
    private var storedShowTabs = 0
    private var storedExcludedFolders = 0

    override var isSearchBarEnabled = true

    private val binding by viewBinding(ActivityMainBinding::inflate)
    //новое
    private var currentlyPlayingTrackId: Long = -1L
    private var isPlayerPlaying: Boolean = false
    private var todayTrack1Id: Long = -1L
    private var todayTrack2Id: Long = -1L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        //норм меню
        //setContentView(binding.root)
        //переделанное меню(внизу)
        setContentView(R.layout.main_menumf)
        recentTracksManager = RecentTracksManager(this)
// Вызываем обновление нашего GridLayout
        updateRecentTracksUI()
        updateTodayTracksUI()

        appLaunched(BuildConfig.APPLICATION_ID)
        setupOptionsMenu()
        refreshMenuItems()
        setupEdgeToEdge(
            padBottomImeAndSystem = buildList {
                add(binding.mainTabsHolder)
                if (getVisibleTabs().size == 1) {
                    add(binding.currentTrackBar.root)
                }
            }
        )
        storeStateVariables()
        setupTabs()
        //setupCurrentTrackBar(binding.currentTrackBar.root)
        //внизу новое. если не раб то удал
        val trackBar = findViewById<org.fossify.musicplayer.views.CurrentTrackBar>(R.id.current_track_bar_main)
        if (trackBar != null) {
            setupCurrentTrackBar(trackBar)
        }
        //конец

        handlePermission(getPermissionToRequest()) {
            if (it) {
                initActivity()
            } else {
                toast(org.fossify.commons.R.string.no_storage_permissions)
                finish()
            }
        }

        volumeControlStream = AudioManager.STREAM_MUSIC
        checkWhatsNewDialog()
        checkAppOnSDCard()
    }


    override fun onResume() {
        super.onResume()
        handleNotificationIntent(intent)
        if (storedShowTabs != config.showTabs) {
            config.lastUsedViewPagerPage = 0
            System.exit(0)
            return
        }

        updateMenuColors()
        updateTextColors(binding.mainHolder)
        setupTabColors()
        val properTextColor = getProperTextColor()
        val properPrimaryColor = getProperPrimaryColor()
        binding.sleepTimerHolder.background = ColorDrawable(getProperBackgroundColor())
        binding.sleepTimerStop.applyColorFilter(properTextColor)
        binding.loadingProgressBar.setIndicatorColor(properPrimaryColor)
        binding.loadingProgressBar.trackColor = properPrimaryColor.adjustAlpha(LOWER_ALPHA)

        getAllFragments().forEach {
            it.setupColors(properTextColor, properPrimaryColor)
        }

        if (storedExcludedFolders != config.excludedFolders.hashCode()) {
            refreshAllFragments()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    override fun onPause() {
        super.onPause()
        storeStateVariables()
        config.lastUsedViewPagerPage = binding.viewPager.currentItem
    }

    override fun onDestroy() {
        super.onDestroy()
        bus?.unregister(this)
    }

    override fun onBackPressedCompat(): Boolean {
        return if (binding.mainMenu.isSearchOpen) {
            binding.mainMenu.closeSearch()
            true
        } else {
            false
        }
    }

    private fun refreshMenuItems(position: Int = binding.viewPager.currentItem) {
        binding.mainMenu.requireToolbar().menu.apply {
            val tab = getVisibleTabs()[position]
            val isPlaylistFragment = tab == TAB_PLAYLISTS
            findItem(R.id.create_new_playlist).isVisible = isPlaylistFragment
            findItem(R.id.create_playlist_from_folder).isVisible = isPlaylistFragment
            findItem(R.id.import_playlist).isVisible = isPlaylistFragment
            findItem(R.id.more_apps_from_us).isVisible = !resources.getBoolean(org.fossify.commons.R.bool.hide_google_relations)
        }
    }

    private fun setupOptionsMenu() {
        binding.mainMenu.requireToolbar().inflateMenu(R.menu.menu_main)
        binding.mainMenu.toggleHideOnScroll(false)
        binding.mainMenu.setupMenu()

        binding.mainMenu.onSearchClosedListener = {
            getAllFragments().forEach {
                it.onSearchClosed()
            }
        }

        binding.mainMenu.onSearchTextChangedListener = { text ->
            getCurrentFragment()?.onSearchQueryChanged(text)
        }

        binding.mainMenu.requireToolbar().setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.sort -> showSortingDialog()
                R.id.rescan_media -> refreshAllFragments(showProgress = true)
                R.id.sleep_timer -> showSleepTimer()
                R.id.create_new_playlist -> createNewPlaylist()
                R.id.create_playlist_from_folder -> createPlaylistFromFolder()
                R.id.import_playlist -> tryImportPlaylist()
                R.id.equalizer -> launchEqualizer()
                R.id.more_apps_from_us -> launchMoreAppsFromUsIntent()
                R.id.settings -> launchSettings()
                R.id.about -> launchAbout()
                else -> return@setOnMenuItemClickListener false
            }
            return@setOnMenuItemClickListener true
        }
    }

    private fun updateMenuColors() {
        binding.mainMenu.updateColors()
    }

    private fun storeStateVariables() {
        config.apply {
            storedShowTabs = showTabs
            storedExcludedFolders = config.excludedFolders.hashCode()
        }
    }

    private fun initActivity() {
        bus = EventBus.getDefault()
        bus!!.register(this)
        // trigger a scan first so that the fragments will accurately reflect the scanning state
        mediaScanner.scan()
        initFragments()
        binding.sleepTimerStop.setOnClickListener { stopSleepTimer() }

        refreshAllFragments()
    }

    private fun refreshAllFragments(showProgress: Boolean = config.appRunCount == 1) {
        if (showProgress) {
            binding.loadingProgressBar.show()
        }

        handleNotificationPermission { granted ->
            mediaScanner.scan(progress = showProgress && granted) { complete ->
                runOnUiThread {
                    getAllFragments().forEach {
                        it.setupFragment(this)
                    }

                    if (complete) {
                        binding.loadingProgressBar.hide()
                        withPlayer {
                            if (currentMediaItem == null) {
                                maybePreparePlayer()
                            } else {
                                sendCommand(CustomCommands.RELOAD_CONTENT)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun initFragments() {
        binding.viewPager.adapter = ViewPagerAdapter(this)
        binding.viewPager.offscreenPageLimit = tabsList.size - 1
        binding.viewPager.addOnPageChangeListener(object : ViewPager.OnPageChangeListener {
            override fun onPageScrollStateChanged(state: Int) {}

            override fun onPageScrolled(position: Int, positionOffset: Float, positionOffsetPixels: Int) {}

            override fun onPageSelected(position: Int) {
                binding.mainTabsHolder.getTabAt(position)?.select()
                getAllFragments().forEach {
                    it.finishActMode()
                }
                refreshMenuItems(position)
            }
        })
        binding.viewPager.currentItem = config.lastUsedViewPagerPage
    }

    private fun setupTabs() {
        binding.mainTabsHolder.removeAllTabs()
        getVisibleTabs().forEach { value ->
            binding.mainTabsHolder.newTab().setCustomView(org.fossify.commons.R.layout.bottom_tablayout_item).apply {
                val tabItemBinding = BottomTablayoutItemBinding.bind(customView!!)
                tabItemBinding.tabItemIcon.setImageDrawable(getTabIcon(value))
                tabItemBinding.tabItemLabel.text = getTabLabel(value)
                AutofitHelper.create(tabItemBinding.tabItemLabel)
                binding.mainTabsHolder.addTab(this)
            }
        }

        binding.mainTabsHolder.onTabSelectionChanged(
            tabUnselectedAction = {
                updateBottomTabItemColors(it.customView, false)
            },
            tabSelectedAction = {
                binding.viewPager.currentItem = it.position
                updateBottomTabItemColors(it.customView, true)
                binding.viewPager.post {
                    getAdapter()?.getFragmentAt(it.position)?.onSearchQueryChanged(
                        text = binding.mainMenu.getCurrentQuery()
                    )
                }
            }
        )

        binding.mainTabsHolder.beGoneIf(binding.mainTabsHolder.tabCount == 1)
    }

    private fun setupTabColors() {
        val activeView = binding.mainTabsHolder.getTabAt(binding.viewPager.currentItem)?.customView
        updateBottomTabItemColors(activeView, true)

        getInactiveTabIndexes(binding.viewPager.currentItem).forEach { index ->
            val inactiveView = binding.mainTabsHolder.getTabAt(index)?.customView
            updateBottomTabItemColors(inactiveView, false)
        }

        val bottomBarColor = getBottomNavigationBackgroundColor()
        binding.mainTabsHolder.setBackgroundColor(bottomBarColor)
    }

    private fun getInactiveTabIndexes(activeIndex: Int) = (0 until tabsList.size).filter { it != activeIndex }

    private fun getTabIcon(position: Int): Drawable {
        val drawableId = when (position) {
            TAB_PLAYLISTS -> R.drawable.ic_playlist_vector
            TAB_FOLDERS -> R.drawable.ic_folders_vector
            TAB_ARTISTS -> org.fossify.commons.R.drawable.ic_person_vector
            TAB_ALBUMS -> R.drawable.ic_album_vector
            TAB_GENRES -> R.drawable.ic_genre_vector
            else -> R.drawable.ic_music_note_vector
        }

        return resources.getColoredDrawableWithColor(drawableId, getProperTextColor())
    }

    private fun getTabLabel(position: Int): String {
        val stringId = when (position) {
            TAB_PLAYLISTS -> R.string.playlists
            TAB_FOLDERS -> R.string.folders
            TAB_ARTISTS -> R.string.artists
            TAB_ALBUMS -> R.string.albums
            TAB_GENRES -> R.string.genres
            else -> R.string.tracks
        }

        return resources.getString(stringId)
    }

    private fun showSortingDialog() {
        getCurrentFragment()?.onSortOpen(this)
    }

    private fun createNewPlaylist() {
        NewPlaylistDialog(this) {
            EventBus.getDefault().post(Events.PlaylistsUpdated())
        }
    }

    private fun createPlaylistFromFolder() {
        FilePickerDialog(this, pickFile = false, enforceStorageRestrictions = false) {
            createPlaylistFrom(it)
        }
    }

    private fun createPlaylistFrom(path: String) {
        ensureBackgroundThread {
            getFolderTracks(path, true) { tracks ->
                runOnUiThread {
                    NewPlaylistDialog(this) { playlistId ->
                        tracks.forEach {
                            it.playListId = playlistId
                        }

                        ensureBackgroundThread {
                            audioHelper.insertTracks(tracks)
                            EventBus.getDefault().post(Events.PlaylistsUpdated())
                        }
                    }
                }
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, resultData: Intent?) {
        super.onActivityResult(requestCode, resultCode, resultData)
        if (requestCode == PICK_IMPORT_SOURCE_INTENT && resultCode == RESULT_OK && resultData?.data != null) {
            tryImportPlaylistFromFile(resultData.data!!)
        }
    }

    private fun tryImportPlaylistFromFile(uri: Uri) {
        when {
            uri.scheme == "file" -> showImportPlaylistDialog(uri.path!!)
            uri.scheme == "content" -> {
                val tempFile = getTempFile("imports", uri.path!!.getFilenameFromPath())
                if (tempFile == null) {
                    toast(org.fossify.commons.R.string.unknown_error_occurred)
                    return
                }

                try {
                    val inputStream = contentResolver.openInputStream(uri)
                    val out = FileOutputStream(tempFile)
                    inputStream!!.copyTo(out)

                    showImportPlaylistDialog(tempFile.absolutePath)
                } catch (e: Exception) {
                    showErrorToast(e)
                }
            }

            else -> toast(org.fossify.commons.R.string.invalid_file_format)
        }
    }

    private fun tryImportPlaylist() {
        if (isQPlus()) {
            hideKeyboard()
            Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = MIME_TYPE_M3U

                try {
                    startActivityForResult(this, PICK_IMPORT_SOURCE_INTENT)
                } catch (e: ActivityNotFoundException) {
                    toast(org.fossify.commons.R.string.system_service_disabled, Toast.LENGTH_LONG)
                } catch (e: Exception) {
                    showErrorToast(e)
                }
            }
        } else {
            handlePermission(PERMISSION_READ_STORAGE) { granted ->
                if (granted) {
                    showFilePickerDialog()
                }
            }
        }
    }

    private fun showFilePickerDialog() {
        FilePickerDialog(this, enforceStorageRestrictions = false) { path ->
            SelectPlaylistDialog(this) { id ->
                importPlaylist(path, id)
            }
        }
    }

    private fun showImportPlaylistDialog(path: String) {
        SelectPlaylistDialog(this) { id ->
            importPlaylist(path, id)
        }
    }

    private fun importPlaylist(path: String, id: Int) {
        ensureBackgroundThread {
            M3uImporter(this) { result ->
                runOnUiThread {
                    toast(
                        when (result) {
                            ImportResult.IMPORT_OK -> org.fossify.commons.R.string.importing_successful
                            ImportResult.IMPORT_PARTIAL -> org.fossify.commons.R.string.importing_some_entries_failed
                            else -> org.fossify.commons.R.string.importing_failed
                        }
                    )

                    getAdapter()?.getPlaylistsFragment()?.setupFragment(this)
                }
            }.importPlaylist(path, id)
        }
    }

    private fun showSleepTimer() {
        val minutes = getString(org.fossify.commons.R.string.minutes_raw)
        val hour = resources.getQuantityString(org.fossify.commons.R.plurals.hours, 1, 1)

        val items = arrayListOf(
            RadioItem(5 * 60, "5 $minutes"),
            RadioItem(10 * 60, "10 $minutes"),
            RadioItem(20 * 60, "20 $minutes"),
            RadioItem(30 * 60, "30 $minutes"),
            RadioItem(60 * 60, hour)
        )

        if (items.none { it.id == config.lastSleepTimerSeconds }) {
            val lastSleepTimerMinutes = config.lastSleepTimerSeconds / 60
            val text = resources.getQuantityString(org.fossify.commons.R.plurals.minutes, lastSleepTimerMinutes, lastSleepTimerMinutes)
            items.add(RadioItem(config.lastSleepTimerSeconds, text))
        }

        items.sortBy { it.id }
        items.add(RadioItem(-1, getString(org.fossify.commons.R.string.custom)))

        RadioGroupDialog(this, items, config.lastSleepTimerSeconds) {
            if (it as Int == -1) {
                SleepTimerCustomDialog(this) {
                    if (it > 0) {
                        pickedSleepTimer(it)
                    }
                }
            } else if (it > 0) {
                pickedSleepTimer(it)
            }
        }
    }

    private fun pickedSleepTimer(seconds: Int) {
        config.lastSleepTimerSeconds = seconds
        config.sleepInTS = System.currentTimeMillis() + seconds * 1000
        startSleepTimer()
    }

    private fun startSleepTimer() {
        binding.sleepTimerHolder.fadeIn()
        withPlayer {
            sendCommand(CustomCommands.TOGGLE_SLEEP_TIMER)
        }
    }

    private fun stopSleepTimer() {
        binding.sleepTimerHolder.fadeOut()
        withPlayer {
            sendCommand(CustomCommands.TOGGLE_SLEEP_TIMER)
        }
    }

    private fun getAdapter() = binding.viewPager.adapter as? ViewPagerAdapter

    private fun getAllFragments() = getAdapter()?.getAllFragments().orEmpty()

    private fun getCurrentFragment() = getAdapter()?.getCurrentFragment()

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun sleepTimerChanged(event: Events.SleepTimerChanged) {
        binding.sleepTimerValue.text = event.seconds.getFormattedDuration()
        binding.sleepTimerHolder.beVisible()

        if (event.seconds == 0) {
            finish()
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun playlistsUpdated(event: Events.PlaylistsUpdated) {
        getAdapter()?.getPlaylistsFragment()?.setupFragment(this)
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun tracksUpdated(event: Events.RefreshTracks) {
        getAdapter()?.getTracksFragment()?.setupFragment(this)
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun shouldRefreshFragments(event: Events.RefreshFragments) {
        refreshAllFragments()
    }
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun refreshRecentTracks(event: Events.RefreshRecentTracks) {
        updateRecentTracksUI()
    }


    private fun launchEqualizer() {
        hideKeyboard()
        startActivity(Intent(applicationContext, EqualizerActivity::class.java))
    }

    private fun launchSettings() {
        hideKeyboard()
        startActivity(Intent(applicationContext, SettingsActivity::class.java))
    }

    private fun launchAbout() {
        val licenses = LICENSE_EVENT_BUS or LICENSE_GLIDE or LICENSE_M3U_PARSER or LICENSE_AUTOFITTEXTVIEW

        val faqItems = arrayListOf(
            FAQItem(R.string.faq_1_title, R.string.faq_1_text),
            FAQItem(org.fossify.commons.R.string.faq_1_title_commons, org.fossify.commons.R.string.faq_1_text_commons),
            FAQItem(org.fossify.commons.R.string.faq_4_title_commons, org.fossify.commons.R.string.faq_4_text_commons),
            FAQItem(org.fossify.commons.R.string.faq_9_title_commons, org.fossify.commons.R.string.faq_9_text_commons)
        )

        if (!resources.getBoolean(org.fossify.commons.R.bool.hide_google_relations)) {
            faqItems.add(FAQItem(org.fossify.commons.R.string.faq_2_title_commons, org.fossify.commons.R.string.faq_2_text_commons))
            faqItems.add(FAQItem(org.fossify.commons.R.string.faq_6_title_commons, org.fossify.commons.R.string.faq_6_text_commons))
        }

        startAboutActivity(R.string.app_name, licenses, BuildConfig.VERSION_NAME, faqItems, true)
    }

    private fun checkWhatsNewDialog() {
        arrayListOf<Release>().apply {
            checkWhatsNew(this, BuildConfig.VERSION_CODE)
        }
    }

    private fun handleNotificationIntent(intent: Intent) {
        val shouldOpenPlayer = intent.getBooleanExtra(EXTRA_OPEN_PLAYER, false)

        if (shouldOpenPlayer) {
            intent.removeExtra(EXTRA_OPEN_PLAYER)
            Intent(this, TrackActivity::class.java).apply {
                startActivity(this)
            }
        }
    }
    private fun updateRecentTracksUI() {
        val tracks = recentTracksManager.getRecentTracks()

        val itemIds   = arrayOf(R.id.recentItem1, R.id.recentItem2, R.id.recentItem3, R.id.recentItem4, R.id.recentItem5, R.id.recentItem6)
        val titleIds  = arrayOf(R.id.recentTitle1, R.id.recentTitle2, R.id.recentTitle3, R.id.recentTitle4, R.id.recentTitle5, R.id.recentTitle6)
        val artistIds = arrayOf(R.id.recentArtist1, R.id.recentArtist2, R.id.recentArtist3, R.id.recentArtist4, R.id.recentArtist5, R.id.recentArtist6)
        val imageIds  = arrayOf(R.id.recentImage1, R.id.recentImage2, R.id.recentImage3, R.id.recentImage4, R.id.recentImage5, R.id.recentImage6)
        val lottieIds = arrayOf(R.id.lottiePlay1, R.id.lottiePlay2, R.id.lottiePlay3, R.id.lottiePlay4, R.id.lottiePlay5, R.id.lottiePlay6)

        for (i in 0 until 6) {
            val layout = findViewById<LinearLayout>(itemIds[i]) ?: continue
            val title  = findViewById<TextView>(titleIds[i])   ?: continue
            val artist = findViewById<TextView>(artistIds[i])  ?: continue
            val image  = findViewById<ImageView>(imageIds[i])  ?: continue
            val lottie = findViewById<LottieAnimationView>(lottieIds[i]) ?: continue

            if (i < tracks.size) {
                val track = tracks[i]
                layout.visibility = View.VISIBLE
                title.text  = track.title
                artist.text = track.artist

                // Загрузка обложки через Glide
                com.bumptech.glide.Glide.with(this)
                    .load(track.coverUri)
                    .placeholder(R.drawable.ic_headset)
                    .error(R.drawable.ic_headset)
                    .into(image)

                // Сбрасываем анимацию lottie перед установкой состояния
                lottie.cancelAnimation()
                lottie.progress = 0f

                layout.setOnClickListener {
                    recentTracksManager.addTrack(track)
                    // Ищем полный объект Track по id для воспроизведения
                    ensureBackgroundThread {
                        val allTracks = audioHelper.getAllTracks()
                        val fullTrack = allTracks.firstOrNull { it.mediaStoreId == track.id }
                        runOnUiThread {
                            if (fullTrack != null) {
                                playTrack(fullTrack)
                            }
                            updateRecentTracksUI()
                        }
                    }
                }
            } else {
                layout.visibility = View.INVISIBLE
                // Сбрасываем анимацию у скрытых карточек
                lottie.cancelAnimation()
                lottie.progress = 0f
            }
        }
    }
    private fun updateTodayTracksUI() {
        // Получаем все треки из MediaStore через audioHelper
        ensureBackgroundThread {
            val allTracks = audioHelper.getAllTracks() // список всех Track в приложении

            if (allTracks.isEmpty()) return@ensureBackgroundThread

            // Берём два случайных, не повторяющихся трека
            val shuffled = allTracks.shuffled()
            val track1 = shuffled.getOrNull(0)
            val track2 = shuffled.getOrNull(1)

            runOnUiThread {
                if (track1 != null) bindTodayItem(
                    itemId   = R.id.todayItem1,
                    titleId  = R.id.todayTitle1,
                    artistId = R.id.todayArtist1,
                    imageId  = R.id.todayImage1,
                    lottieId = R.id.lottiePlaytoday1,
                    track    = track1,
                    trackSlot = 1          // ← добавь это
                )
                if (track2 != null) bindTodayItem(
                    itemId   = R.id.todayItem2,
                    titleId  = R.id.todayTitle2,
                    artistId = R.id.todayArtist2,
                    imageId  = R.id.todayImage2,
                    lottieId = R.id.lottiePlaytoday2,
                    track    = track2,
                    trackSlot = 2          // ← добавь это
                )
            }
        }
    }

    private fun bindTodayItem(
        itemId: Int,
        titleId: Int,
        artistId: Int,
        imageId: Int,
        lottieId: Int,
        track: Track,
        trackSlot: Int  // 1 или 2 — какой слот "сегодня"
    ) {
        val layout = findViewById<LinearLayout>(itemId) ?: return
        val title  = findViewById<TextView>(titleId)    ?: return
        val artist = findViewById<TextView>(artistId)   ?: return
        val image  = findViewById<ImageView>(imageId)   ?: return
        val lottie = findViewById<LottieAnimationView>(lottieId) ?: return

        // Сохраняем id трека в нужную переменную
        if (trackSlot == 1) todayTrack1Id = track.mediaStoreId
        else todayTrack2Id = track.mediaStoreId

        title.text  = track.title
        artist.text = track.artist

        // Изначально lottie скрыт — покажем только если этот трек играет
        lottie.visibility = View.INVISIBLE

        com.bumptech.glide.Glide.with(this)
            .load(track.coverArt)
            .placeholder(R.drawable.ic_headset)
            .error(R.drawable.ic_headset)
            .into(image)

        val clickListener = View.OnClickListener {
            recentTracksManager.addTrack(
                RecentTrack(
                    id       = track.mediaStoreId,
                    title    = track.title,
                    artist   = track.artist,
                    coverUri = track.coverArt ?: ""
                )
            )
            updateRecentTracksUI()
            playTrack(track)
        }

        layout.setOnClickListener(clickListener)
        lottie.setOnClickListener(clickListener)
    }
    private fun refreshLottieStates() {
        // --- Сетка "Недавнее" ---
        val recentTracks = recentTracksManager.getRecentTracks()
        val recentLottieIds = arrayOf(
            R.id.lottiePlay1, R.id.lottiePlay2, R.id.lottiePlay3,
            R.id.lottiePlay4, R.id.lottiePlay5, R.id.lottiePlay6
        )
        for (i in recentLottieIds.indices) {
            val lottie = findViewById<LottieAnimationView>(recentLottieIds[i]) ?: continue
            val track  = recentTracks.getOrNull(i)

            if (track != null && track.id == currentlyPlayingTrackId) {
                // Это текущий трек
                lottie.visibility = View.VISIBLE
                if (isPlayerPlaying) {
                    // Показываем анимацию "идёт воспроизведение"
                    lottie.playAnimation()
                } else {
                    // Показываем стоп-кадр "пауза"
                    lottie.cancelAnimation()
                    lottie.progress = 0.5f
                }
            } else {
                // Не текущий трек — скрываем lottie
                lottie.cancelAnimation()
                lottie.progress = 0f
                lottie.visibility = View.INVISIBLE
            }
        }

        // --- Сетка "Послушайте сегодня" ---
        val todayLottieIds = arrayOf(R.id.lottiePlaytoday1, R.id.lottiePlaytoday2)
        val todayTrackIds  = arrayOf(todayTrack1Id, todayTrack2Id) // добавим эти переменные ниже

        for (i in todayLottieIds.indices) {
            val lottie = findViewById<LottieAnimationView>(todayLottieIds[i]) ?: continue
            if (todayTrackIds[i] == currentlyPlayingTrackId) {
                lottie.visibility = View.VISIBLE
                if (isPlayerPlaying) {
                    lottie.playAnimation()
                } else {
                    lottie.cancelAnimation()
                    lottie.progress = 0.5f
                }
            } else {
                lottie.cancelAnimation()
                lottie.progress = 0f
                lottie.visibility = View.INVISIBLE
            }
        }
    }
    override fun onIsPlayingChanged(isPlaying: Boolean) {
        super.onIsPlayingChanged(isPlaying)
        isPlayerPlaying = isPlaying
        refreshLottieStates()
    }

    override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
        super.onMediaItemTransition(mediaItem, reason)
        // Получаем mediaStoreId из mediaItem
        val id = mediaItem?.mediaId?.toLongOrNull() ?: -1L
        currentlyPlayingTrackId = id
        refreshLottieStates()
    }
    private fun playTrack(track: Track) {
        currentlyPlayingTrackId = track.mediaStoreId
        isPlayerPlaying = true
        refreshLottieStates()

        // Получаем полную очередь треков и запускаем нужный
        ensureBackgroundThread {
            val allTracks = audioHelper.getAllTracks()
            // Ищем индекс нужного трека в общем списке
            val startIndex = allTracks.indexOfFirst { it.mediaStoreId == track.mediaStoreId }
                .takeIf { it >= 0 } ?: 0

            runOnUiThread {
                // prepareAndPlay сам откроет TrackActivity и запустит воспроизведение с начала
                prepareAndPlay(
                    tracks = allTracks,
                    startIndex = startIndex,
                    startPositionMs = 0L,
                    startActivity = true
                )
            }
        }
    }

}
