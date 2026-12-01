// Interface languages. Wording follows Stremio's own translations (github.com/Stremio/stremio-translations, MIT)
// wherever Stremio has the same label; StremiOffline-only labels are added alongside.
'use strict';
const I18N = {
  en: {
    NAV_HOME: 'Home', NAV_LIBRARY: 'Library', NAV_DISCOVER: 'Discover', NAV_DOWNLOADS: 'Downloads', NAV_SEARCH: 'Search', NAV_SETTINGS: 'Settings', NAV_MENU: 'Menu',
    NAV_GUIDE: '<kbd>↑</kbd><kbd>↓</kbd> Move <kbd>Enter</kbd> Open',
    PLAY_NOW: 'Play now', RESUME: 'Resume', CHOOSE_STREAM: 'Choose stream', DOWNLOAD: 'Download', DETAILS: 'Details',
    CONTINUE_WATCHING: 'Continue watching', SAVED: 'Saved', ON: 'On', OFF: 'Off', SECONDS: '{{n}} seconds', SECOND: '1 second',

    SETTINGS_LABEL: 'Settings', SETTINGS_NAV_GENERAL: 'General', SETTINGS_NAV_PLAYER: 'Player', SETTINGS_NAV_STREAMING: 'Streaming',
    SETTINGS_NAV_OFFLINE: 'Downloads', SETTINGS_NAV_INTEGRATIONS: 'Integrations', SETTINGS_ABOUT: 'About',
    SETTINGS_GROUP_LANGUAGE_DISPLAY: 'Language and display', SETTINGS_INTERFACE_LANGUAGE: 'Interface Language',
    SETTINGS_UI_ZOOM: 'Interface zoom', SETTINGS_UI_ZOOM_DESC: 'Makes text and posters larger or smaller on this device.',
    SETTINGS_SHOW_TITLE_UNDER_CATALOG_ITEMS: 'Show title under catalog items',
    SETTINGS_BLUR_UNWATCHED_IMAGE: 'Blur unwatched episodes image', SETTINGS_BLUR_DESC: 'Avoids spoilers in episode thumbnails.',
    SETTINGS_ACCOUNT: 'Account', SETTINGS_ACCOUNT_SOURCES: 'Stremio account & sources',
    SETTINGS_SECTION_SUBTITLES: 'Subtitles', SETTINGS_SECTION_AUDIO: 'Audio', SETTINGS_SECTION_CONTROLS: 'Controls',
    SETTINGS_SECTION_AUTO_PLAY: 'Auto-Play', SETTINGS_SECTION_ADVANCED: 'Advanced',
    SETTINGS_SUBTITLES_LANGUAGE: 'Subtitles languages', SETTINGS_SUBTITLES_AUTO_SELECT: 'Automatic subtitles selection',
    SETTINGS_SUBTITLES_AUTO_DESC: 'Tries a subtitle in your languages when a stream starts.',
    SETTINGS_SUBTITLES_SIZE: 'Default Subtitles Size', SETTINGS_SUBTITLES_COLOR: 'Subtitles color',
    SETTINGS_SUBTITLES_BACKGROUND: 'Subtitles background', SETTINGS_SUBTITLES_EDGES: 'Subtitles edges',
    SETTINGS_SUBTITLES_PREVIEW: 'Subtitles preview', SETTINGS_SUBTITLES_PREVIEW_TEXT: "I'll be there in a minute.",
    SETTINGS_SUBTITLES_ALL_PLAYERS: 'Applies to Media3, mpv and VLC.',
    SIZE_SMALL: 'Small', SIZE_MEDIUM: 'Medium', SIZE_LARGE: 'Large', SIZE_XL: 'Extra large', SIZE_XXL: 'Largest',
    SETTINGS_SUBTITLES_COLOR_WHITE: 'White', SETTINGS_SUBTITLES_COLOR_YELLOW: 'Yellow', SETTINGS_SUBTITLES_COLOR_CYAN: 'Cyan',
    SETTINGS_SUBTITLES_COLOR_GREEN: 'Green', SETTINGS_SUBTITLES_COLOR_MAGENTA: 'Magenta',
    BG_NONE: 'None', BG_SEMI: 'Semi-transparent', BG_SOLID: 'Solid black',
    EDGE_NONE: 'None', SETTINGS_SUBTITLES_EDGES_SHADOW: 'Shadow', EDGE_OUTLINE: 'Outline',
    SETTINGS_AI_SUBS: 'AI subtitles', SETTINGS_AI_SUBS_DESC: 'Translate subtitles to Greek with your local model, API keys or accounts.',
    SETTINGS_DEFAULT_AUDIO_TRACK: 'Default Audio Track', SETTINGS_AUDIO_PASSTHROUGH: 'Audio passthrough',
    SETTINGS_PASSTHROUGH_DESC: 'Sends Dolby Digital, Dolby Digital Plus and DTS untouched to a soundbar or receiver. Turn off if you hear nothing.',
    SETTINGS_REWIND_FAST_FORWARD_DURATION: 'Rewind & Fast-forward duration', SETTINGS_SEEK_DESC: 'One press of Left/Right on the remote, or of the ±s buttons.',
    SETTINGS_PROGRESSIVE_SEEK: 'Progressive seeking', SETTINGS_PROGRESSIVE_DESC: 'Holding Left/Right seeks faster the longer you hold.',
    SETTINGS_BINGE: 'Auto-play next episode', SETTINGS_BINGE_DESC: 'When an episode ends, the next one starts.',
    SETTINGS_NEXT_VIDEO_POPUP_DURATION: 'Next video popup duration', SETTINGS_NEXT_POPUP_DESC: 'Countdown shown at the end credits before the next episode.',
    SETTINGS_INTRO_SKIP: 'Skip opening credits', INTRO_AUTO: 'Skip automatically', INTRO_BUTTON: 'Show a Skip button',
    SETTINGS_DEFAULT_PLAYER: 'Default player', PLAYER_MEDIA3: 'Media3 (ExoPlayer, Stremio’s player)', PLAYER_VLC: 'VLC',
    PLAYER_MPV: 'mpv (as in Stremio)', PLAYER_EXTERNAL: 'External player',
    SETTINGS_FALLBACK: 'Try another player if one fails', SETTINGS_FALLBACK_DESC: 'If a stream or file won’t play, it reopens at the same spot in the next player.',
    SETTINGS_FRAME_RATE: 'Match frame rate', SETTINGS_FRAME_RATE_DESC: 'Switches the TV to the film’s frame rate (24, 25, 50 Hz…) so camera pans don’t judder.',
    SETTINGS_SYNC_PROGRESS: 'Sync watch progress with Stremio', SETTINGS_SYNC_PROGRESS_DESC: 'Resume where you stopped in Stremio or on another device.',
    SETTINGS_DOWNLOAD_QUALITY: 'Download quality', SETTINGS_STORAGE: 'Download location',
    SETTINGS_NEW_EPISODES: 'New episode alerts', SETTINGS_NEW_EPISODES_DESC: 'Notify me when an episode from a saved series is released.',
    SETTINGS_CHECK_UPDATES: 'Check for updates', SETTINGS_CHECK_UPDATES_DESC: 'Download and install the latest release.',
    SETTINGS_AUTO_UPDATE: 'Tell me about new versions', SETTINGS_AUTO_UPDATE_DESC: 'Checks for a new version when the app opens.',
    SETTINGS_VERSION: 'Version', SETTINGS_ABOUT_APP: 'About StremiOffline', SETTINGS_ABOUT_DESC: 'Version, build and release notes',
    TOAST_SAVED: 'Saved',
    AUDIO_LANGUAGE: 'Audio language', AUDIO_REQUIRE: 'Downloads require a labeled {{lang}} audio track.', AUDIO_REQUIRE_OR: 'Downloads require {{lang}} or English audio.',
    LANG_ell: 'Greek', LANG_eng: 'English', LANG_spa: 'Spanish', LANG_fre: 'French', LANG_ger: 'German', LANG_ita: 'Italian', LANG_por: 'Portuguese', LANG_tur: 'Turkish',
  },
  el: {
    NAV_HOME: 'Αρχική', NAV_LIBRARY: 'Βιβλιοθήκη', NAV_DISCOVER: 'Ανακάλυψη', NAV_DOWNLOADS: 'Λήψεις', NAV_SEARCH: 'Αναζήτηση', NAV_SETTINGS: 'Ρυθμίσεις', NAV_MENU: 'Μενού',
    NAV_GUIDE: '<kbd>↑</kbd><kbd>↓</kbd> Μετακίνηση <kbd>Enter</kbd> Άνοιγμα',
    PLAY_NOW: 'Αναπαραγωγή', RESUME: 'Συνέχεια', CHOOSE_STREAM: 'Επιλογή ροής', DOWNLOAD: 'Λήψη', DETAILS: 'Λεπτομέρειες',
    CONTINUE_WATCHING: 'Συνέχιση παρακολούθησης', SAVED: 'Αποθηκεύτηκε', ON: 'Ενεργό', OFF: 'Ανενεργό', SECONDS: '{{n}} δευτερόλεπτα', SECOND: '1 δευτερόλεπτο',

    SETTINGS_LABEL: 'Ρυθμίσεις', SETTINGS_NAV_GENERAL: 'Γενικά', SETTINGS_NAV_PLAYER: 'Αναπαραγωγή', SETTINGS_NAV_STREAMING: 'Ροή',
    SETTINGS_NAV_OFFLINE: 'Λήψεις', SETTINGS_NAV_INTEGRATIONS: 'Ενσωματώσεις', SETTINGS_ABOUT: 'Πληροφορίες',
    SETTINGS_GROUP_LANGUAGE_DISPLAY: 'Γλώσσα και εμφάνιση', SETTINGS_INTERFACE_LANGUAGE: 'Γλώσσα εφαρμογής',
    SETTINGS_UI_ZOOM: 'Ζουμ διεπαφής', SETTINGS_UI_ZOOM_DESC: 'Μεγαλώνει ή μικραίνει κείμενα και αφίσες σε αυτή τη συσκευή.',
    SETTINGS_SHOW_TITLE_UNDER_CATALOG_ITEMS: 'Εμφάνιση τίτλου κάτω από τα στοιχεία καταλόγου',
    SETTINGS_BLUR_UNWATCHED_IMAGE: 'Θόλωμα εικόνας μη παρακολουθημένων επεισοδίων', SETTINGS_BLUR_DESC: 'Αποφεύγει τα spoilers στις μικρογραφίες επεισοδίων.',
    SETTINGS_ACCOUNT: 'Λογαριασμός', SETTINGS_ACCOUNT_SOURCES: 'Λογαριασμός Stremio και πηγές',
    SETTINGS_SECTION_SUBTITLES: 'Υπότιτλοι', SETTINGS_SECTION_AUDIO: 'Ήχος', SETTINGS_SECTION_CONTROLS: 'Χειρισμός',
    SETTINGS_SECTION_AUTO_PLAY: 'Αυτόματη αναπαραγωγή', SETTINGS_SECTION_ADVANCED: 'Για προχωρημένους',
    SETTINGS_SUBTITLES_LANGUAGE: 'Γλώσσες υποτίτλων', SETTINGS_SUBTITLES_AUTO_SELECT: 'Αυτόματη επιλογή υποτίτλων',
    SETTINGS_SUBTITLES_AUTO_DESC: 'Δοκιμάζει υπότιτλο στις γλώσσες σας όταν ξεκινά μια ροή.',
    SETTINGS_SUBTITLES_SIZE: 'Προεπιλεγμένο μέγεθος υποτίτλων', SETTINGS_SUBTITLES_COLOR: 'Χρώμα υποτίτλων',
    SETTINGS_SUBTITLES_BACKGROUND: 'Φόντο υποτίτλων', SETTINGS_SUBTITLES_EDGES: 'Άκρα υποτίτλων',
    SETTINGS_SUBTITLES_PREVIEW: 'Προεπισκόπηση υποτίτλων', SETTINGS_SUBTITLES_PREVIEW_TEXT: 'Θα είμαι εκεί σε ένα λεπτό.',
    SETTINGS_SUBTITLES_ALL_PLAYERS: 'Ισχύει για Media3, mpv και VLC.',
    SIZE_SMALL: 'Μικρό', SIZE_MEDIUM: 'Μεσαίο', SIZE_LARGE: 'Μεγάλο', SIZE_XL: 'Πολύ μεγάλο', SIZE_XXL: 'Μέγιστο',
    SETTINGS_SUBTITLES_COLOR_WHITE: 'Λευκό', SETTINGS_SUBTITLES_COLOR_YELLOW: 'Κίτρινο', SETTINGS_SUBTITLES_COLOR_CYAN: 'Κυανό',
    SETTINGS_SUBTITLES_COLOR_GREEN: 'Πράσινο', SETTINGS_SUBTITLES_COLOR_MAGENTA: 'Ματζέντα',
    BG_NONE: 'Χωρίς', BG_SEMI: 'Ημιδιαφανές', BG_SOLID: 'Μαύρο',
    EDGE_NONE: 'Χωρίς', SETTINGS_SUBTITLES_EDGES_SHADOW: 'Σκιά', EDGE_OUTLINE: 'Περίγραμμα',
    SETTINGS_AI_SUBS: 'Υπότιτλοι AI', SETTINGS_AI_SUBS_DESC: 'Μετάφραση υποτίτλων στα ελληνικά με τοπικό μοντέλο, κλειδιά API ή λογαριασμούς.',
    SETTINGS_DEFAULT_AUDIO_TRACK: 'Προεπιλεγμένο κομμάτι ήχου', SETTINGS_AUDIO_PASSTHROUGH: 'Διαβίβαση ήχου',
    SETTINGS_PASSTHROUGH_DESC: 'Στέλνει Dolby Digital, Dolby Digital Plus και DTS αυτούσια σε soundbar ή ενισχυτή. Απενεργοποιήστε αν δεν ακούτε τίποτα.',
    SETTINGS_REWIND_FAST_FORWARD_DURATION: 'Χρονική διάρκεια παράκαμψης χρόνου βίντεο', SETTINGS_SEEK_DESC: 'Ένα πάτημα Αριστερά/Δεξιά στο τηλεχειριστήριο ή στα κουμπιά ±s.',
    SETTINGS_PROGRESSIVE_SEEK: 'Προοδευτική μετακίνηση', SETTINGS_PROGRESSIVE_DESC: 'Όσο κρατάτε πατημένο Αριστερά/Δεξιά, τόσο πιο γρήγορα μετακινείται.',
    SETTINGS_BINGE: 'Αυτόματη αναπαραγωγή επόμενου επεισοδίου', SETTINGS_BINGE_DESC: 'Όταν τελειώνει ένα επεισόδιο, ξεκινά το επόμενο.',
    SETTINGS_NEXT_VIDEO_POPUP_DURATION: 'Διάρκεια αναδυόμενου παραθύρου για το επόμενο βίντεο', SETTINGS_NEXT_POPUP_DESC: 'Αντίστροφη μέτρηση στους τίτλους τέλους πριν από το επόμενο επεισόδιο.',
    SETTINGS_INTRO_SKIP: 'Παράλειψη τίτλων αρχής', INTRO_AUTO: 'Αυτόματη παράλειψη', INTRO_BUTTON: 'Κουμπί παράλειψης',
    SETTINGS_DEFAULT_PLAYER: 'Προεπιλεγμένο πρόγραμμα αναπαραγωγής', PLAYER_MEDIA3: 'Media3 (ExoPlayer, όπως στο Stremio)', PLAYER_VLC: 'VLC',
    PLAYER_MPV: 'mpv (όπως στο Stremio)', PLAYER_EXTERNAL: 'Εξωτερική εφαρμογή',
    SETTINGS_FALLBACK: 'Δοκιμή άλλου προγράμματος αν αποτύχει', SETTINGS_FALLBACK_DESC: 'Αν μια ροή ή ένα αρχείο δεν παίζει, ανοίγει στο ίδιο σημείο στο επόμενο πρόγραμμα.',
    SETTINGS_FRAME_RATE: 'Ταίριασμα ρυθμού καρέ', SETTINGS_FRAME_RATE_DESC: 'Η τηλεόραση γυρίζει στον ρυθμό καρέ της ταινίας (24, 25, 50 Hz…) για ομαλή κίνηση.',
    SETTINGS_SYNC_PROGRESS: 'Συγχρονισμός προόδου με το Stremio', SETTINGS_SYNC_PROGRESS_DESC: 'Συνεχίστε από εκεί που σταματήσατε στο Stremio ή σε άλλη συσκευή.',
    SETTINGS_DOWNLOAD_QUALITY: 'Ποιότητα λήψης', SETTINGS_STORAGE: 'Τοποθεσία λήψεων',
    SETTINGS_NEW_EPISODES: 'Ειδοποιήσεις νέων επεισοδίων', SETTINGS_NEW_EPISODES_DESC: 'Ειδοποίηση όταν κυκλοφορεί επεισόδιο από αποθηκευμένη σειρά.',
    SETTINGS_CHECK_UPDATES: 'Έλεγχος για ενημερώσεις', SETTINGS_CHECK_UPDATES_DESC: 'Λήψη και εγκατάσταση της νεότερης έκδοσης.',
    SETTINGS_AUTO_UPDATE: 'Ειδοποίηση για νέες εκδόσεις', SETTINGS_AUTO_UPDATE_DESC: 'Ελέγχει για νέα έκδοση όταν ανοίγει η εφαρμογή.',
    SETTINGS_VERSION: 'Έκδοση', SETTINGS_ABOUT_APP: 'Σχετικά με το StremiOffline', SETTINGS_ABOUT_DESC: 'Έκδοση, build και σημειώσεις έκδοσης',
    TOAST_SAVED: 'Αποθηκεύτηκε',
    AUDIO_LANGUAGE: 'Γλώσσα ήχου', AUDIO_REQUIRE: 'Οι λήψεις απαιτούν κομμάτι ήχου με ετικέτα {{lang}}.', AUDIO_REQUIRE_OR: 'Οι λήψεις απαιτούν ήχο {{lang}} ή αγγλικά.',
    LANG_ell: 'Ελληνικά', LANG_eng: 'Αγγλικά', LANG_spa: 'Ισπανικά', LANG_fre: 'Γαλλικά', LANG_ger: 'Γερμανικά', LANG_ita: 'Ιταλικά', LANG_por: 'Πορτογαλικά', LANG_tur: 'Τουρκικά',
  },
};
const UI_LANGUAGE_NAMES = { en: 'English', el: 'Ελληνικά' };
let UI_LANG = (() => { try { return localStorage.getItem('ui-lang') || 'en'; } catch { return 'en'; } })();

/** Translated text for key, with {{name}} placeholders filled from vars; falls back to English, then the key. */
function t(key, vars) {
  let text = (I18N[UI_LANG] && I18N[UI_LANG][key]) ?? I18N.en[key] ?? key;
  if (vars) for (const [k, v] of Object.entries(vars)) text = text.split(`{{${k}}}`).join(v);
  return text;
}

/** Applies the interface language and zoom saved in Settings, and labels the static navigation. */
function applyInterface(settings) {
  if (settings?.uiLanguage && I18N[settings.uiLanguage]) {
    UI_LANG = settings.uiLanguage;
    try { localStorage.setItem('ui-lang', UI_LANG); } catch { /* storage unavailable */ }
  }
  document.documentElement.lang = UI_LANG;
  if (settings?.uiZoom) document.body.style.zoom = `${settings.uiZoom}%`;
  document.body.classList.toggle('show-titles', !!settings?.showTitles);
  document.body.classList.toggle('blur-unwatched', !!settings?.blurUnwatched);
  const labels = { home: 'NAV_HOME', library: 'NAV_LIBRARY', discover: 'NAV_DISCOVER', downloads: 'NAV_DOWNLOADS', search: 'NAV_SEARCH', settings: 'NAV_SETTINGS' };
  document.querySelectorAll('#tabs a[data-tab]').forEach((a) => { const span = a.querySelector('span'); if (span && labels[a.dataset.tab]) span.textContent = t(labels[a.dataset.tab]); });
  const menu = document.querySelector('#menu-toggle span'); if (menu) menu.textContent = t('NAV_MENU');
  const guide = document.querySelector('.nav-guide'); if (guide) guide.innerHTML = t('NAV_GUIDE');
}
applyInterface(null);
