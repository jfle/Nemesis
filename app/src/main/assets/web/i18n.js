// Interface languages. Some labels reuse wording from an MIT-licensed translation project
// (see assets/licenses/translations.txt); AtlasMedia Player-only labels are added alongside.
'use strict';
const I18N = {
  en: {
    NAV_HOME: 'Home', NAV_LIBRARY: 'Library', NAV_DISCOVER: 'Discover', NAV_DOWNLOADS: 'Downloads', NAV_SEARCH: 'Search', NAV_SETTINGS: 'Settings', NAV_MENU: 'Menu', NAV_APPS: 'My Apps',
    APPS_TITLE: 'My Apps', APPS_EMPTY: 'You have not added any apps. Add apps such as Greek TV Lite to open them from here.',
    APPS_ADD: 'Add apps', APPS_MANAGE: 'Manage', APPS_NOT_INSTALLED: 'Not installed on this device',
    APPS_ADDED_SECTION: 'My Apps', APPS_ADDED_DESC: 'They appear on the My Apps page in this order.',
    APPS_DEVICE: 'Apps on this device', APPS_DEVICE_DESC: 'Select an app to add it or remove it.',
    APPS_FILTER: 'Find an app', APPS_NONE_ADDED: 'No apps added yet.', APPS_NO_MATCH: 'No app found.',
    APPS_REMOVE: 'Remove', APPS_MOVE_UP: 'Move up', APPS_MOVE_DOWN: 'Move down', APPS_OPEN: 'Open',
    APPS_ADDED_TOAST: '{{name}} added to My Apps', APPS_REMOVED_TOAST: '{{name}} removed',
    APPS_ONLY_IN_APP: 'My Apps works in the AtlasMedia Player Android app.', SETTINGS_NAV_APPS: 'My Apps',
    APPS_HIDDEN_SECTION: 'Hidden apps', APPS_HIDDEN: 'Hidden', APPS_HIDE: 'Hide', APPS_UNHIDE: 'Show',
    APPS_HIDDEN_TOAST: '{{name}} is hidden. It appears only after the PIN.', APPS_UNHIDDEN_TOAST: '{{name}} is visible to everyone',
    APPS_SET_PIN: 'Set a PIN', APPS_SET_PIN_DESC: 'A 4-digit PIN lets you hide apps. They appear only after you type the PIN.',
    APPS_SHOW_HIDDEN: 'Show hidden apps', APPS_SHOW_HIDDEN_DESC: 'Type the PIN to show and manage hidden apps.',
    APPS_LOCK: 'Lock', APPS_LOCK_DESC: 'Hide them again now. They also lock when you leave My Apps or AtlasMedia Player.',
    APPS_CHANGE_PIN: 'Change PIN', APPS_REMOVE_PIN: 'Remove PIN', APPS_REMOVE_PIN_DESC: 'Every hidden app becomes visible to everyone.',
    APPS_ENTER_PIN: 'Enter PIN', APPS_NEW_PIN: 'New PIN', APPS_NEW_PIN_DESC: 'Choose 4 digits.', APPS_CONFIRM_PIN: 'Type the new PIN again',
    APPS_PIN_MISMATCH: 'The PINs did not match. Try again.', APPS_PIN_SAVED: 'PIN saved', APPS_PIN_REMOVED: 'PIN removed. No apps are hidden.',
    APPS_PIN_DELETE: 'Delete digit', APPS_PIN_CANCEL: 'Cancel',
    NAV_GUIDE: '<kbd>↑</kbd><kbd>↓</kbd> Move <kbd>Enter</kbd> Open',
    PLAY_NOW: 'Play now', RESUME: 'Resume', CHOOSE_STREAM: 'Choose stream', DOWNLOAD: 'Download', DETAILS: 'Details',
    CONTINUE_WATCHING: 'Continue watching', EPISODES_SHORT: 'ep', SAVED: 'Saved', ON: 'On', OFF: 'Off', SECONDS: '{{n}} seconds', SECOND: '1 second',
    PREVIEW_LOADING: 'Loading preview…', PREVIEW_SHOW: 'Show details', PREVIEW_TRAILER: 'Trailer',
    PREVIEW_SAVE: 'Add to My Library', PREVIEW_REMOVE: 'Remove from My Library',
    PREVIEW_WATCHED: 'Mark watched', PREVIEW_UNWATCHED: 'Mark unwatched', PREVIEW_UNAVAILABLE: 'Preview unavailable. Try opening the full title.',
    RETRY_SUBTITLE_TRANSLATION: 'Retry subtitle translation', RETRY_SUBTITLE_TRANSLATION_DESC: 'Find, translate and sync subtitles for this download',
    SUBTITLE_RETRY_STARTED: 'Subtitle retry started. You’ll get a notice when it finishes.',
    RECENT_NOTICES: 'Recent notices',
    CLAUDE_SUBTITLES: 'Translate with Claude Pro', CLAUDE_SUBTITLES_DESC: 'Export a source subtitle, translate it in Claude, then import the translated SRT here.',
    CLAUDE_EXPORT: 'Export subtitle for Claude', CLAUDE_IMPORT: 'Import Greek subtitle', CLAUDE_PASTE: 'Paste Greek subtitle',

    SAVER_SECTION: 'Screen saver', SAVER_ON: 'Screen saver', SAVER_ON_DESC: 'Shows artwork from your library when nothing happens for a while and protects the screen from burn-in.',
    SAVER_DELAY: 'Start after', SAVER_DELAY_DESC: 'Without remote or touch input. A paused video starts it after 3 minutes at most.',
    SAVER_CONTENT: 'Show', SAVER_CONTENT_DESC: 'Smart starts with Continue watching, then new episodes and your library.', SAVER_SMART: 'Smart', SAVER_LIBRARY: 'My library only', SAVER_CLOCK: 'Clock only',
    SAVER_DIM: 'Dim to a black clock after', SAVER_DIM_DESC: 'Keeps bright pictures from staying on the screen for long.',
    SAVER_SLEEP: 'Let the screen sleep after', SAVER_SLEEP_DESC: 'Counted from dimming. Downloads keep running.',
    SAVER_NEVER: 'Never', SAVER_MINUTES: '{{n}} minutes', SAVER_HOUR: '1 hour', SAVER_HOURS: '{{n}} hours', SAVER_PREVIEW: 'Preview the screen saver',
    SAVER_HINT: 'OK opens this title · any other key returns', SAVER_HINT_CLOCK: 'Press any key to return',
    SAVER_NEW_EPISODE: 'New episode {{when}}', SAVER_TODAY: 'today', SAVER_TOMORROW: 'tomorrow', SAVER_YESTERDAY: 'yesterday', SAVER_DOWNLOADING: 'Downloading {{pct}}%',
    SETTINGS_LABEL: 'Settings', SETTINGS_NAV_GENERAL: 'General', SETTINGS_NAV_PLAYER: 'Player', SETTINGS_NAV_STREAMING: 'Streaming',
    SETTINGS_NAV_OFFLINE: 'Downloads', SETTINGS_NAV_INTEGRATIONS: 'Integrations', SETTINGS_ABOUT: 'About',
    SETTINGS_GROUP_LANGUAGE_DISPLAY: 'Language and display', SETTINGS_INTERFACE_LANGUAGE: 'Interface Language',
    SETTINGS_UI_ZOOM: 'Interface zoom', SETTINGS_UI_ZOOM_DESC: 'Makes text and posters larger or smaller on this device.',
    SETTINGS_SHOW_TITLE_UNDER_CATALOG_ITEMS: 'Show title under catalog items',
    SETTINGS_BLUR_UNWATCHED_IMAGE: 'Blur unwatched episodes image', SETTINGS_BLUR_DESC: 'Avoids spoilers in episode thumbnails.',
    SETTINGS_ACCOUNT: 'Account', SETTINGS_ACCOUNT_SOURCES: 'AtlasMedia Server & stream source',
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
    SETTINGS_PREPARE: 'Get ready before playing', SETTINGS_PREPARE_DESC: 'Media3: finds and translates subtitles, checks their timing, matches the TV refresh rate and looks up the recap and intro before the video starts, with a checklist.',
    SETTINGS_NEXT_VIDEO_POPUP_DURATION: 'Next video popup duration', SETTINGS_NEXT_POPUP_DESC: 'Countdown shown at the end credits before the next episode.',
    SETTINGS_INTRO_SKIP: 'Skip opening credits', INTRO_AUTO: 'Skip automatically', INTRO_BUTTON: 'Show a Skip button',
    SETTINGS_DEFAULT_PLAYER: 'Default player', PLAYER_MEDIA3: 'Media3 (ExoPlayer)', PLAYER_VLC: 'VLC',
    PLAYER_MPV: 'mpv', PLAYER_EXTERNAL: 'External player',
    SETTINGS_FALLBACK: 'Try another player if one fails', SETTINGS_FALLBACK_DESC: 'If a stream or file won’t play, it reopens at the same spot in the next player.',
    SETTINGS_FRAME_RATE: 'Match frame rate', SETTINGS_TUNNELING: 'Tunneled playback', SETTINGS_TUNNELING_DESC: 'TV boxes only, Media3 player. Smoother 4K and HDR. Turns itself off for a title if the picture does not appear.', SETTINGS_FRAME_RATE_DESC: 'Switches the TV to the film’s frame rate (24, 25, 50 Hz…) so camera pans don’t judder.',
    SETTINGS_SYNC_PROGRESS: 'Sync watch progress with your account', SETTINGS_SYNC_PROGRESS_DESC: 'Resume where you stopped, on this or another device.',
    SETTINGS_DOWNLOAD_QUALITY: 'Download quality', SETTINGS_STORAGE: 'Download location',
    SETTINGS_NEW_EPISODES: 'New episode alerts', SETTINGS_NEW_EPISODES_DESC: 'Notify me when an episode from a saved series is released.',
    SETTINGS_CHECK_UPDATES: 'Check for updates', SETTINGS_CHECK_UPDATES_DESC: 'Download and install the latest release.',
    SETTINGS_AUTO_UPDATE: 'Tell me about new versions', SETTINGS_AUTO_UPDATE_DESC: 'Checks for a new version when the app opens.',
    SETTINGS_VERSION: 'Version', SETTINGS_ABOUT_APP: 'About AtlasMedia Player', SETTINGS_ABOUT_DESC: 'Version, build and release notes',
    TOAST_SAVED: 'Saved',
    AUDIO_LANGUAGE: 'Audio language', AUDIO_ORDER: 'Audio priority: {{order}}',
    LANG_ell: 'Greek', LANG_eng: 'English', LANG_spa: 'Spanish', LANG_fre: 'French', LANG_ger: 'German', LANG_ita: 'Italian', LANG_por: 'Portuguese', LANG_tur: 'Turkish',
  },
  el: {
    NAV_HOME: 'Αρχική', NAV_LIBRARY: 'Βιβλιοθήκη', NAV_DISCOVER: 'Ανακάλυψη', NAV_DOWNLOADS: 'Λήψεις', NAV_SEARCH: 'Αναζήτηση', NAV_SETTINGS: 'Ρυθμίσεις', NAV_MENU: 'Μενού', NAV_APPS: 'Εφαρμογές',
    APPS_TITLE: 'Οι εφαρμογές μου', APPS_EMPTY: 'Δεν έχετε προσθέσει εφαρμογές. Προσθέστε εφαρμογές όπως το Greek TV Lite για να τις ανοίγετε από εδώ.',
    APPS_ADD: 'Προσθήκη εφαρμογών', APPS_MANAGE: 'Διαχείριση', APPS_NOT_INSTALLED: 'Δεν είναι εγκατεστημένη σε αυτή τη συσκευή',
    APPS_ADDED_SECTION: 'Οι εφαρμογές μου', APPS_ADDED_DESC: 'Με αυτή τη σειρά εμφανίζονται στη σελίδα Οι εφαρμογές μου.',
    APPS_DEVICE: 'Εφαρμογές σε αυτή τη συσκευή', APPS_DEVICE_DESC: 'Επιλέξτε μια εφαρμογή για να την προσθέσετε ή να την αφαιρέσετε.',
    APPS_FILTER: 'Εύρεση εφαρμογής', APPS_NONE_ADDED: 'Δεν έχει προστεθεί καμία εφαρμογή ακόμα.', APPS_NO_MATCH: 'Δεν βρέθηκε εφαρμογή.',
    APPS_REMOVE: 'Αφαίρεση', APPS_MOVE_UP: 'Μετακίνηση πάνω', APPS_MOVE_DOWN: 'Μετακίνηση κάτω', APPS_OPEN: 'Άνοιγμα',
    APPS_ADDED_TOAST: 'Το {{name}} προστέθηκε στις εφαρμογές σας', APPS_REMOVED_TOAST: 'Το {{name}} αφαιρέθηκε',
    APPS_ONLY_IN_APP: 'Οι εφαρμογές μου λειτουργούν μέσα στην εφαρμογή AtlasMedia Player για Android.', SETTINGS_NAV_APPS: 'Οι εφαρμογές μου',
    APPS_HIDDEN_SECTION: 'Κρυφές εφαρμογές', APPS_HIDDEN: 'Κρυφή', APPS_HIDE: 'Απόκρυψη', APPS_UNHIDE: 'Εμφάνιση',
    APPS_HIDDEN_TOAST: 'Το {{name}} είναι κρυφό. Εμφανίζεται μόνο με τον κωδικό PIN.', APPS_UNHIDDEN_TOAST: 'Το {{name}} είναι πλέον ορατό σε όλους',
    APPS_SET_PIN: 'Ορισμός PIN', APPS_SET_PIN_DESC: 'Με ένα τετραψήφιο PIN μπορείτε να κρύψετε εφαρμογές. Εμφανίζονται μόνο όταν πληκτρολογήσετε το PIN.',
    APPS_SHOW_HIDDEN: 'Εμφάνιση κρυφών εφαρμογών', APPS_SHOW_HIDDEN_DESC: 'Πληκτρολογήστε το PIN για να δείτε και να διαχειριστείτε τις κρυφές εφαρμογές.',
    APPS_LOCK: 'Κλείδωμα', APPS_LOCK_DESC: 'Κρύψτε τες ξανά τώρα. Κλειδώνουν επίσης όταν φύγετε από τις εφαρμογές μου ή το AtlasMedia Player.',
    APPS_CHANGE_PIN: 'Αλλαγή PIN', APPS_REMOVE_PIN: 'Κατάργηση PIN', APPS_REMOVE_PIN_DESC: 'Όλες οι κρυφές εφαρμογές γίνονται ορατές σε όλους.',
    APPS_ENTER_PIN: 'Εισαγωγή PIN', APPS_NEW_PIN: 'Νέο PIN', APPS_NEW_PIN_DESC: 'Επιλέξτε 4 ψηφία.', APPS_CONFIRM_PIN: 'Πληκτρολογήστε ξανά το νέο PIN',
    APPS_PIN_MISMATCH: 'Τα PIN δεν ταιριάζουν. Δοκιμάστε ξανά.', APPS_PIN_SAVED: 'Το PIN αποθηκεύτηκε', APPS_PIN_REMOVED: 'Το PIN καταργήθηκε. Καμία εφαρμογή δεν είναι κρυφή.',
    APPS_PIN_DELETE: 'Διαγραφή ψηφίου', APPS_PIN_CANCEL: 'Ακύρωση',
    NAV_GUIDE: '<kbd>↑</kbd><kbd>↓</kbd> Μετακίνηση <kbd>Enter</kbd> Άνοιγμα',
    PLAY_NOW: 'Αναπαραγωγή', RESUME: 'Συνέχεια', CHOOSE_STREAM: 'Επιλογή ροής', DOWNLOAD: 'Λήψη', DETAILS: 'Λεπτομέρειες',
    CONTINUE_WATCHING: 'Συνέχιση παρακολούθησης', EPISODES_SHORT: 'επ.', SAVED: 'Αποθηκεύτηκε', ON: 'Ενεργό', OFF: 'Ανενεργό', SECONDS: '{{n}} δευτερόλεπτα', SECOND: '1 δευτερόλεπτο',
    PREVIEW_LOADING: 'Φόρτωση προεπισκόπησης…', PREVIEW_SHOW: 'Προβολή λεπτομερειών', PREVIEW_TRAILER: 'Τρέιλερ',
    PREVIEW_SAVE: 'Προσθήκη στη Βιβλιοθήκη μου', PREVIEW_REMOVE: 'Αφαίρεση από τη Βιβλιοθήκη μου',
    PREVIEW_WATCHED: 'Σήμανση ως προβληθέν', PREVIEW_UNWATCHED: 'Σήμανση ως μη προβληθέν', PREVIEW_UNAVAILABLE: 'Η προεπισκόπηση δεν είναι διαθέσιμη. Δοκιμάστε να ανοίξετε τις λεπτομέρειες του τίτλου.',
    RETRY_SUBTITLE_TRANSLATION: 'Επανάληψη μετάφρασης υποτίτλων', RETRY_SUBTITLE_TRANSLATION_DESC: 'Εύρεση, μετάφραση και συγχρονισμός υποτίτλων για τη λήψη',
    SUBTITLE_RETRY_STARTED: 'Η επανάληψη ξεκίνησε. Θα λάβετε ειδοποίηση μόλις ολοκληρωθεί.',
    RECENT_NOTICES: 'Πρόσφατες ειδοποιήσεις',
    CLAUDE_SUBTITLES: 'Μετάφραση με Claude Pro', CLAUDE_SUBTITLES_DESC: 'Εξαγάγετε έναν υπότιτλο, μεταφράστε τον στο Claude και εισαγάγετε εδώ το μεταφρασμένο SRT.',
    CLAUDE_EXPORT: 'Εξαγωγή υποτίτλου για Claude', CLAUDE_IMPORT: 'Εισαγωγή ελληνικού υποτίτλου', CLAUDE_PASTE: 'Επικόλληση ελληνικού υποτίτλου',

    SAVER_SECTION: 'Προφύλαξη οθόνης', SAVER_ON: 'Προφύλαξη οθόνης', SAVER_ON_DESC: 'Δείχνει εικόνες από τη βιβλιοθήκη σας όταν δεν γίνεται τίποτα για λίγο και προστατεύει την οθόνη από αποτυπώματα.',
    SAVER_DELAY: 'Έναρξη μετά από', SAVER_DELAY_DESC: 'Χωρίς χρήση τηλεχειριστηρίου ή αφής. Ένα βίντεο σε παύση την ξεκινά το πολύ μετά από 3 λεπτά.',
    SAVER_CONTENT: 'Εμφάνιση', SAVER_CONTENT_DESC: 'Η έξυπνη ξεκινά με τη Συνέχεια παρακολούθησης, μετά νέα επεισόδια και τη βιβλιοθήκη σας.', SAVER_SMART: 'Έξυπνη', SAVER_LIBRARY: 'Μόνο η βιβλιοθήκη μου', SAVER_CLOCK: 'Μόνο ρολόι',
    SAVER_DIM: 'Σκοτεινό ρολόι μετά από', SAVER_DIM_DESC: 'Οι φωτεινές εικόνες δεν μένουν πολύ ώρα στην οθόνη.',
    SAVER_SLEEP: 'Η οθόνη μπορεί να σβήσει μετά από', SAVER_SLEEP_DESC: 'Μετρά από το σκοτείνιασμα. Οι λήψεις συνεχίζονται.',
    SAVER_NEVER: 'Ποτέ', SAVER_MINUTES: '{{n}} λεπτά', SAVER_HOUR: '1 ώρα', SAVER_HOURS: '{{n}} ώρες', SAVER_PREVIEW: 'Προεπισκόπηση προφύλαξης οθόνης',
    SAVER_HINT: 'OK ανοίγει τον τίτλο · οποιοδήποτε άλλο πλήκτρο επιστρέφει', SAVER_HINT_CLOCK: 'Πατήστε οποιοδήποτε πλήκτρο για επιστροφή',
    SAVER_NEW_EPISODE: 'Νέο επεισόδιο {{when}}', SAVER_TODAY: 'σήμερα', SAVER_TOMORROW: 'αύριο', SAVER_YESTERDAY: 'χθες', SAVER_DOWNLOADING: 'Λήψη {{pct}}%',
    SETTINGS_LABEL: 'Ρυθμίσεις', SETTINGS_NAV_GENERAL: 'Γενικά', SETTINGS_NAV_PLAYER: 'Αναπαραγωγή', SETTINGS_NAV_STREAMING: 'Ροή',
    SETTINGS_NAV_OFFLINE: 'Λήψεις', SETTINGS_NAV_INTEGRATIONS: 'Ενσωματώσεις', SETTINGS_ABOUT: 'Πληροφορίες',
    SETTINGS_GROUP_LANGUAGE_DISPLAY: 'Γλώσσα και εμφάνιση', SETTINGS_INTERFACE_LANGUAGE: 'Γλώσσα εφαρμογής',
    SETTINGS_UI_ZOOM: 'Ζουμ διεπαφής', SETTINGS_UI_ZOOM_DESC: 'Μεγαλώνει ή μικραίνει κείμενα και αφίσες σε αυτή τη συσκευή.',
    SETTINGS_SHOW_TITLE_UNDER_CATALOG_ITEMS: 'Εμφάνιση τίτλου κάτω από τα στοιχεία καταλόγου',
    SETTINGS_BLUR_UNWATCHED_IMAGE: 'Θόλωμα εικόνας μη παρακολουθημένων επεισοδίων', SETTINGS_BLUR_DESC: 'Αποφεύγει τα spoilers στις μικρογραφίες επεισοδίων.',
    SETTINGS_ACCOUNT: 'Λογαριασμός', SETTINGS_ACCOUNT_SOURCES: 'AtlasMedia Server και πηγή streams',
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
    SETTINGS_PREPARE: 'Προετοιμασία πριν την αναπαραγωγή', SETTINGS_PREPARE_DESC: 'Media3: βρίσκει και μεταφράζει υπότιτλους, ελέγχει τον συγχρονισμό τους, ταιριάζει τη συχνότητα της τηλεόρασης και εντοπίζει περίληψη και εισαγωγή πριν ξεκινήσει το βίντεο, με λίστα ελέγχου.',
    SETTINGS_NEXT_VIDEO_POPUP_DURATION: 'Διάρκεια αναδυόμενου παραθύρου για το επόμενο βίντεο', SETTINGS_NEXT_POPUP_DESC: 'Αντίστροφη μέτρηση στους τίτλους τέλους πριν από το επόμενο επεισόδιο.',
    SETTINGS_INTRO_SKIP: 'Παράλειψη τίτλων αρχής', INTRO_AUTO: 'Αυτόματη παράλειψη', INTRO_BUTTON: 'Κουμπί παράλειψης',
    SETTINGS_DEFAULT_PLAYER: 'Προεπιλεγμένο πρόγραμμα αναπαραγωγής', PLAYER_MEDIA3: 'Media3 (ExoPlayer)', PLAYER_VLC: 'VLC',
    PLAYER_MPV: 'mpv', PLAYER_EXTERNAL: 'Εξωτερική εφαρμογή',
    SETTINGS_FALLBACK: 'Δοκιμή άλλου προγράμματος αν αποτύχει', SETTINGS_FALLBACK_DESC: 'Αν μια ροή ή ένα αρχείο δεν παίζει, ανοίγει στο ίδιο σημείο στο επόμενο πρόγραμμα.',
    SETTINGS_TUNNELING: 'Αναπαραγωγή tunneling', SETTINGS_TUNNELING_DESC: 'Μόνο σε TV box, με το Media3. Πιο ομαλό 4K και HDR. Απενεργοποιείται για τον τίτλο αν δεν εμφανιστεί εικόνα.', SETTINGS_FRAME_RATE: 'Ταίριασμα ρυθμού καρέ', SETTINGS_FRAME_RATE_DESC: 'Η τηλεόραση γυρίζει στον ρυθμό καρέ της ταινίας (24, 25, 50 Hz…) για ομαλή κίνηση.',
    SETTINGS_SYNC_PROGRESS: 'Συγχρονισμός προόδου με τον λογαριασμό σας', SETTINGS_SYNC_PROGRESS_DESC: 'Συνεχίστε από εκεί που σταματήσατε, σε αυτή ή σε άλλη συσκευή.',
    SETTINGS_DOWNLOAD_QUALITY: 'Ποιότητα λήψης', SETTINGS_STORAGE: 'Τοποθεσία λήψεων',
    SETTINGS_NEW_EPISODES: 'Ειδοποιήσεις νέων επεισοδίων', SETTINGS_NEW_EPISODES_DESC: 'Ειδοποίηση όταν κυκλοφορεί επεισόδιο από αποθηκευμένη σειρά.',
    SETTINGS_CHECK_UPDATES: 'Έλεγχος για ενημερώσεις', SETTINGS_CHECK_UPDATES_DESC: 'Λήψη και εγκατάσταση της νεότερης έκδοσης.',
    SETTINGS_AUTO_UPDATE: 'Ειδοποίηση για νέες εκδόσεις', SETTINGS_AUTO_UPDATE_DESC: 'Ελέγχει για νέα έκδοση όταν ανοίγει η εφαρμογή.',
    SETTINGS_VERSION: 'Έκδοση', SETTINGS_ABOUT_APP: 'Σχετικά με το AtlasMedia Player', SETTINGS_ABOUT_DESC: 'Έκδοση, build και σημειώσεις έκδοσης',
    TOAST_SAVED: 'Αποθηκεύτηκε',
    AUDIO_LANGUAGE: 'Γλώσσα ήχου', AUDIO_ORDER: 'Σειρά προτίμησης ήχου: {{order}}',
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
  try { window.Android?.setNavSounds?.(settings?.navSounds !== false); } catch { /* plain browser */ }
  const labels = { home: 'NAV_HOME', library: 'NAV_LIBRARY', discover: 'NAV_DISCOVER', downloads: 'NAV_DOWNLOADS', local: 'NAV_LOCAL', apps: 'NAV_APPS', search: 'NAV_SEARCH', settings: 'NAV_SETTINGS' };
  document.querySelectorAll('#tabs a[data-tab]').forEach((a) => { const span = a.querySelector('span'); if (span && labels[a.dataset.tab]) span.textContent = t(labels[a.dataset.tab]); });
  const menu = document.querySelector('#menu-toggle span'); if (menu) menu.textContent = t('NAV_MENU');
  const guide = document.querySelector('.nav-guide'); if (guide) guide.innerHTML = t('NAV_GUIDE');
}
applyInterface(null);

// Title page, library and pages redesigned for 4.0.
Object.assign(I18N.en, {
  BACK: 'Back', LOADING: 'Loading…', OFFLINE: 'Offline', WATCHED: 'Watched', PCT_WATCHED: '{{n}}% watched', N_WATCHED: '{{n}} watched', IN_PROGRESS: 'In progress',
  IN_LIBRARY: 'In Library', ADD_TO_LIBRARY: 'Add to Library', TRAILER: 'Trailer', MARK_WATCHED: 'Mark as watched', MARK_UNWATCHED: 'Mark as unwatched',
  DISMISS: 'Dismiss', PLAY: 'Play', DOWNLOADED: 'Downloaded', WAITING_DOWNLOAD: 'Waiting to download…', PAUSED: 'Paused', DOWNLOADING: 'Downloading…',
  CHOOSE_QUALITY: 'Choose quality', NO_EPISODES: 'No episodes found.', SPECIALS: 'Specials', SEASON: 'Season', SEASON_N: 'Season {{n}}',
  PREVIOUS_SEASON: 'Previous season', NEXT_SEASON: 'Next season', MARK_SEASON_WATCHED: 'Mark season watched', MARK_SEASON_UNWATCHED: 'Mark season unwatched',
  DOWNLOAD_SEASON: 'Download season ({{n}})', DOWNLOAD_UNWATCHED: 'Download unwatched ({{n}})', UP_NEXT: 'Up next', COMING_ON: 'Coming {{date}}',
  DOWNLOAD_OPTIONS_FOR: 'Download options for {{name}}', DIRECTOR: 'Director', WRITERS: 'Writers', CAST: 'Cast',
});
Object.assign(I18N.el, {
  BACK: 'Πίσω', LOADING: 'Φόρτωση…', OFFLINE: 'Εκτός σύνδεσης', WATCHED: 'Προβλήθηκε', PCT_WATCHED: '{{n}}% προβλήθηκε', N_WATCHED: '{{n}} προβλήθηκαν', IN_PROGRESS: 'Σε εξέλιξη',
  IN_LIBRARY: 'Στη βιβλιοθήκη', ADD_TO_LIBRARY: 'Εισαγωγή στη βιβλιοθήκη', TRAILER: 'Τρέιλερ', MARK_WATCHED: 'Σήμανση ως προβεβλημένο', MARK_UNWATCHED: 'Σήμανση ως μη προβεβλημένο',
  DISMISS: 'Απόρριψη', PLAY: 'Αναπαραγωγή', DOWNLOADED: 'Έχει ληφθεί', WAITING_DOWNLOAD: 'Αναμονή για λήψη…', PAUSED: 'Σε παύση', DOWNLOADING: 'Λήψη…',
  CHOOSE_QUALITY: 'Επιλογή ποιότητας', NO_EPISODES: 'Δεν βρέθηκαν επεισόδια.', SPECIALS: 'Ειδικά', SEASON: 'Κύκλος', SEASON_N: 'Κύκλος {{n}}',
  PREVIOUS_SEASON: 'Προηγούμενος κύκλος', NEXT_SEASON: 'Επόμενος κύκλος', MARK_SEASON_WATCHED: 'Σήμανση κύκλου ως προβεβλημένου', MARK_SEASON_UNWATCHED: 'Σήμανση κύκλου ως μη προβεβλημένου',
  DOWNLOAD_SEASON: 'Λήψη κύκλου ({{n}})', DOWNLOAD_UNWATCHED: 'Λήψη όσων δεν προβλήθηκαν ({{n}})', UP_NEXT: 'Επόμενο', COMING_ON: 'Έρχεται {{date}}',
  DOWNLOAD_OPTIONS_FOR: 'Επιλογές λήψης για {{name}}', DIRECTOR: 'Σκηνοθεσία', WRITERS: 'Σενάριο', CAST: 'Ηθοποιοί',
});

// Greek for every other page. Pages are drawn in English; when Greek is chosen, text and labels are swapped as they
// appear on screen, so new pages, sheets and messages are covered without each one calling t().
const EL_TEXT = new Map(Object.entries({
  // Home, Discover, Search, Calendar
  'Calendar': 'Ημερολόγιο', 'Release calendar': 'Ημερολόγιο κυκλοφοριών', 'Discover': 'Ανακάλυψη', 'Explore catalogs': 'Εξερεύνηση καταλόγων',
  'Greek Movies': 'Ελληνικές ταινίες', 'Greek Series': 'Ελληνικές σειρές',
  'Mini-series (complete)': 'Μίνι σειρές (ολοκληρωμένες)', 'Episodes': 'Επεισόδια', 'Up to 6 episodes': 'Έως 6 επεισόδια',
  'Up to 8 episodes': 'Έως 8 επεισόδια', 'Up to 10 episodes': 'Έως 10 επεισόδια', 'Up to 12 episodes': 'Έως 12 επεισόδια', 'Up to 15 episodes': 'Έως 15 επεισόδια',
  'Popular series': 'Δημοφιλείς σειρές', 'Popular movies': 'Δημοφιλείς ταινίες', 'Top rated series': 'Κορυφαίες σειρές', 'Top rated movies': 'Κορυφαίες ταινίες',
  'View series': 'Προβολή σειράς', 'View movie': 'Προβολή ταινίας', 'Connect your library account': 'Σύνδεση λογαριασμού βιβλιοθήκης',
  'Loading titles…': 'Φόρτωση τίτλων…', 'Loading catalogs…': 'Φόρτωση καταλόγων…', 'Loading…': 'Φόρτωση…', 'Loading streams…': 'Φόρτωση ροών…',
  'No discovery titles are available right now.': 'Δεν υπάρχουν τίτλοι αυτή τη στιγμή.',
  'Discovery needs internet. Your saved files are under Downloads.': 'Η ανακάλυψη χρειάζεται internet. Τα αρχεία σας είναι στις Λήψεις.',
  'Streaming services': 'Υπηρεσίες streaming', 'US catalogs': 'Κατάλογοι ΗΠΑ', 'Type': 'Τύπος', 'Catalog': 'Κατάλογος', 'Genre': 'Είδος', 'Years': 'Χρονιές',
  'Year': 'Έτος', 'Rating': 'Βαθμολογία', 'Sort': 'Ταξινόμηση', 'Sort by': 'Ταξινόμηση', 'Movies': 'Ταινίες', 'Series': 'Σειρές', 'Channels': 'Κανάλια',
  'Live TV': 'Live TV', 'Other': 'Άλλο', 'All': 'Όλα', 'Any': 'Όλα', 'Popular': 'Δημοφιλή', 'Top rated': 'Κορυφαία', 'Newest first': 'Νεότερα πρώτα',
  'Oldest first': 'Παλαιότερα πρώτα', 'Catalog order': 'Σειρά καταλόγου', 'All genres': 'Όλα τα είδη', 'Any year': 'Οποιοδήποτε έτος',
  'Any rating': 'Οποιαδήποτε βαθμολογία', 'Before 1980': 'Πριν το 1980', 'Load more': 'Περισσότερα', 'Clear filters': 'Καθαρισμός φίλτρων',
  'No titles found': 'Δεν βρέθηκαν τίτλοι', 'Try a different catalog or filter.': 'Δοκιμάστε άλλο κατάλογο ή φίλτρο.',
  'No movie or series catalogs are available.': 'Δεν υπάρχουν κατάλογοι ταινιών ή σειρών.', 'Discover catalog': 'Κατάλογος ανακάλυψης',
  'Search': 'Αναζήτηση', 'Search movies and series': 'Αναζήτηση ταινιών και σειρών', 'Search needs internet. Your downloads are ready to watch.': 'Η αναζήτηση χρειάζεται internet. Οι λήψεις σας είναι έτοιμες.',
  "You're offline": 'Δεν υπάρχει σύνδεση', 'Titles': 'Τίτλοι', 'Movie details': 'Λεπτομέρειες ταινίας',
  'Connect your library account to see upcoming episodes from saved series.': 'Συνδέστε τον λογαριασμό βιβλιοθήκης για να βλέπετε τα επόμενα επεισόδια των σειρών σας.',
  'No scheduled releases found for your saved series.': 'Δεν βρέθηκαν προγραμματισμένες κυκλοφορίες για τις σειρές σας.', 'Checking saved series…': 'Έλεγχος σειρών…',
  // Subtitles 5.4: subtitle language and translation sources
  'Subtitle language': 'Γλώσσα υποτίτλων', 'The language subtitles are shown in. Separate from the interface language.': 'Η γλώσσα στην οποία εμφανίζονται οι υπότιτλοι. Ανεξάρτητη από τη γλώσσα της εφαρμογής.', 'Translate from': 'Μετάφραση από', 'Used only when no subtitle in your subtitle language is found in the video, in your downloads or on OpenSubtitles. A subtitle made for this exact release is preferred, then one with the same frame rate, then this order, then any other language.': 'Χρησιμοποιείται μόνο όταν δεν βρεθεί υπότιτλος στη γλώσσα σας στο βίντεο, στις λήψεις ή στο OpenSubtitles. Προτιμάται υπότιτλος φτιαγμένος για τη συγκεκριμένη έκδοση, μετά ένας με τον ίδιο ρυθμό καρέ, μετά αυτή η σειρά και τέλος οποιαδήποτε άλλη γλώσσα.', 'Add a language': 'Προσθήκη γλώσσας', 'Add a source language': 'Προσθήκη γλώσσας πηγής', 'Show the source subtitle if there is no translation': 'Εμφάνιση του υπότιτλου πηγής όταν δεν υπάρχει μετάφραση', 'Also shown while the first part is being translated.': 'Εμφανίζεται και όσο μεταφράζεται το πρώτο μέρος.', 'Tried first': 'Πρώτη επιλογή', 'Tried second': 'Δεύτερη επιλογή', 'Tried third': 'Τρίτη επιλογή', 'No preferred languages': 'Καμία προτιμώμενη γλώσσα', 'Any available language is translated, best match first.': 'Μεταφράζεται οποιαδήποτε διαθέσιμη γλώσσα, με την καλύτερη αντιστοιχία πρώτα.', 'Preferred source languages': 'Προτιμώμενες γλώσσες πηγής', 'Subtitle appearance': 'Εμφάνιση υποτίτλων', 'All languages are already added.': 'Όλες οι γλώσσες έχουν ήδη προστεθεί.', 'German': 'Γερμανικά', 'French': 'Γαλλικά', 'Italian': 'Ιταλικά', 'Spanish': 'Ισπανικά', 'Bulgarian': 'Βουλγαρικά', 'Croatian': 'Κροατικά', 'Czech': 'Τσεχικά', 'Dutch': 'Ολλανδικά', 'Hungarian': 'Ουγγρικά', 'Polish': 'Πολωνικά', 'Portuguese': 'Πορτογαλικά', 'Romanian': 'Ρουμανικά', 'Russian': 'Ρωσικά', 'Swedish': 'Σουηδικά', 'Turkish': 'Τουρκικά', 'Ukrainian': 'Ουκρανικά',
  // Discover 5.4: catalogs, filters and instant links
  'Catalogs and filters': 'Κατάλογοι και φίλτρα', 'Media type': 'Τύπος', 'Filters': 'Φίλτρα', 'Services': 'Υπηρεσίες',
  'Factual TV': 'Ντοκιμαντέρ & ριάλιτι', 'Categories': 'Κατηγορίες', 'My categories': 'Οι κατηγορίες μου',
  'Reality': 'Ριάλιτι', 'Speed': 'Ταχύτητα', 'Restoration': 'Αναπαλαιώσεις', 'Auctions & storage': 'Δημοπρασίες & αποθήκες',
  'Category': 'Κατηγορία', 'Add to category': 'Προσθήκη σε κατηγορία', 'Manage categories': 'Διαχείριση κατηγοριών',
  'New category': 'Νέα κατηγορία', 'Edit category': 'Επεξεργασία κατηγορίας', 'Create a category': 'Δημιουργία κατηγορίας',
  'Instant only': 'Μόνο άμεσα', 'Instant link': 'Άμεσος σύνδεσμος', 'Not cached': 'Όχι άμεσα',
  'Highest rated': 'Υψηλότερη βαθμολογία', 'Newest': 'Νεότερα', 'Oldest': 'Παλαιότερα',
  'Trending this week': 'Τάσεις της εβδομάδας', 'New releases': 'Νέες κυκλοφορίες', 'New series': 'Νέες σειρές',
  'Limited series': 'Μίνι σειρές', 'Rated 7.5+': 'Βαθμολογία 7.5+', 'Documentaries': 'Ντοκιμαντέρ', 'Reality TV': 'Ριάλιτι',
  'Science & nature': 'Επιστήμη & φύση', 'Cars & restoration': 'Αυτοκίνητα & αναπαλαιώσεις', 'Auctions & collectibles': 'Δημοπρασίες & συλλεκτικά',
  'Popular titles from Cinemeta.': 'Δημοφιλείς τίτλοι από το Cinemeta.', 'Based on weekly activity on TMDB.': 'Με βάση την εβδομαδιαία δραστηριότητα στο TMDB.',
  'Titles released in the past 120 days.': 'Τίτλοι που κυκλοφόρησαν τις τελευταίες 120 ημέρες.',
  'High audience ratings from established titles.': 'Υψηλές βαθμολογίες κοινού από καθιερωμένους τίτλους.',
  'Popular titles with an IMDb rating of 7.5 or higher.': 'Δημοφιλείς τίτλοι με βαθμολογία IMDb 7.5 και άνω.',
  'Films and series originally made in Greek.': 'Ταινίες και σειρές γυρισμένες στα ελληνικά.', 'Completed, single-season series.': 'Ολοκληρωμένες σειρές ενός κύκλου.',
  'Popular documentary series.': 'Δημοφιλείς σειρές ντοκιμαντέρ.', 'Popular reality series.': 'Δημοφιλείς σειρές ριάλιτι.',
  'Science, engineering and wildlife documentaries.': 'Ντοκιμαντέρ επιστήμης, μηχανικής και άγριας ζωής.',
  'Classic cars, custom builds and repairs.': 'Κλασικά αυτοκίνητα, κατασκευές και επισκευές.', 'Storage lockers, auctions, antiques and finds.': 'Αποθήκες, δημοπρασίες, αντίκες και ευρήματα.',
  'Storage, auctions, restoration, makeovers and competitions.': 'Αποθήκες, δημοπρασίες, αναπαλαιώσεις, μεταμορφώσεις και διαγωνισμοί.',
  'Cars, bikes, racing, builds and repairs.': 'Αυτοκίνητα, μηχανές, αγώνες, κατασκευές και επισκευές.',
  'Restorations, repairs, rebuilds and salvage.': 'Αναπαλαιώσεις, επισκευές, ανακατασκευές και διάσωση.',
  'No instant titles yet': 'Δεν υπάρχουν ακόμη άμεσοι τίτλοι', 'Try a different catalog or clear the filters.': 'Δοκιμάστε άλλο κατάλογο ή καθαρίστε τα φίλτρα.',
  'Add a stream provider in Settings to check which titles have instant links.': 'Προσθέστε πάροχο ροών στις Ρυθμίσεις για να ελέγχονται οι άμεσοι σύνδεσμοι.',
  'Action': 'Δράση', 'Adventure': 'Περιπέτεια', 'Animation': 'Κινούμενα σχέδια', 'Biography': 'Βιογραφία', 'Comedy': 'Κωμωδία', 'Crime': 'Έγκλημα',
  'Documentary': 'Ντοκιμαντέρ', 'Drama': 'Δράμα', 'Family': 'Οικογενειακή', 'Fantasy': 'Φαντασίας', 'Film-Noir': 'Φιλμ νουάρ', 'Game-Show': 'Τηλεπαιχνίδι',
  'History': 'Ιστορική', 'Horror': 'Τρόμου', 'Music': 'Μουσική', 'Musical': 'Μιούζικαλ', 'Mystery': 'Μυστηρίου', 'News': 'Ειδήσεις', 'Reality-TV': 'Ριάλιτι',
  'Romance': 'Ρομαντική', 'Sci-Fi': 'Επιστημονικής φαντασίας', 'Sport': 'Αθλητικά', 'Talk-Show': 'Talk show', 'Thriller': 'Θρίλερ', 'War': 'Πολεμική',
  'Western': 'Γουέστερν', 'Action & Adventure': 'Δράση & περιπέτεια', 'Sci-Fi & Fantasy': 'Επιστημονική φαντασία & φαντασία',
  'War & Politics': 'Πόλεμος & πολιτική', 'Kids': 'Παιδικά', 'Soap': 'Σαπουνόπερα',
  // Library
  'My Library': 'Η βιβλιοθήκη μου', 'Refresh library': 'Ανανέωση βιβλιοθήκης', 'Refreshing your library…': 'Ανανέωση της βιβλιοθήκης…', 'Saved titles': 'Αποθηκευμένοι τίτλοι',
  'Recent': 'Πρόσφατα', 'Last watched': 'Τελευταία προβολή', 'A–Z': 'Α–Ω', 'Z–A': 'Ω–Α', 'Most watched': 'Περισσότερες προβολές', 'Watched first': 'Προβεβλημένα πρώτα',
  'Unwatched first': 'Μη προβεβλημένα πρώτα', 'Library filters': 'Φίλτρα βιβλιοθήκης', 'In progress': 'Σε εξέλιξη', 'Not watched': 'Δεν προβλήθηκε',
  'Not watched yet': 'Δεν προβλήθηκε ακόμη', 'Unwatched': 'Μη προβεβλημένα', 'Watched': 'Προβλήθηκε', 'All caught up': 'Είστε ενημερωμένοι',
  'No matching titles': 'Κανένας τίτλος', 'Choose a different filter to see more titles.': 'Επιλέξτε άλλο φίλτρο για περισσότερους τίτλους.',
  'Your library is empty': 'Η βιβλιοθήκη σας είναι άδεια', 'Add titles to your library, then refresh here.': 'Προσθέστε τίτλους στη βιβλιοθήκη σας και ανανεώστε εδώ.',
  'Your movies and series': 'Οι ταινίες και οι σειρές σας', 'Get started': 'Ξεκινήστε', 'View downloads': 'Προβολή λήψεων', 'Loading library': 'Φόρτωση βιβλιοθήκης',
  'Connect your library account to see your library, resume shows, and find the next episode.': 'Συνδέστε τον λογαριασμό βιβλιοθήκης για να βλέπετε τη βιβλιοθήκη σας, να συνεχίζετε σειρές και να βρίσκετε το επόμενο επεισόδιο.',
  "Couldn't load your library": 'Δεν ήταν δυνατή η φόρτωση της βιβλιοθήκης',
  'Add to My Library': 'Εισαγωγή στη βιβλιοθήκη', 'Remove from My Library': 'Αφαίρεση από τη βιβλιοθήκη', 'Added to My Library': 'Προστέθηκε στη βιβλιοθήκη',
  'Removed from My Library': 'Αφαιρέθηκε από τη βιβλιοθήκη', 'Dismiss from Continue Watching': 'Αφαίρεση από τη Συνέχιση παρακολούθησης',
  'Removed from Continue Watching': 'Αφαιρέθηκε από τη Συνέχιση παρακολούθησης', 'Marked watched': 'Σημειώθηκε ως προβεβλημένο', 'Marked unwatched': 'Σημειώθηκε ως μη προβεβλημένο',
  'Season marked watched': 'Ο κύκλος σημειώθηκε ως προβεβλημένος', 'Season marked unwatched': 'Ο κύκλος σημειώθηκε ως μη προβεβλημένος', 'Choose an episode': 'Επιλέξτε επεισόδιο',
  'Next episode': 'Επόμενο επεισόδιο', 'Download next': 'Λήψη επόμενου', 'Download all': 'Λήψη όλων', 'Options': 'Επιλογές', 'View': 'Προβολή', 'Mark': 'Σήμανση',
  // Title page, streams, playing
  'Play': 'Αναπαραγωγή', 'Play now': 'Αναπαραγωγή', 'Choose a stream': 'Επιλογή ροής', 'Choose another stream': 'Επιλογή άλλης ροής', 'Choose quality': 'Επιλογή ποιότητας',
  'Choose quality…': 'Επιλογή ποιότητας…', 'Finding online streams…': 'Αναζήτηση online ροών…', 'Finding the best stream…': 'Αναζήτηση της καλύτερης ροής…',
  'No playable streams': 'Δεν υπάρχουν ροές για αναπαραγωγή', 'No downloadable streams': 'Δεν υπάρχουν ροές για λήψη', 'Couldn’t load streams': 'Δεν φορτώθηκαν οι ροές',
  'No streams match these filters.': 'Καμία ροή δεν ταιριάζει με τα φίλτρα.', 'Your sources returned no direct links for this title.': 'Οι πηγές σας δεν έδωσαν απευθείας συνδέσμους για αυτόν τον τίτλο.',
  'Your sources returned no compatible links.': 'Οι πηγές σας δεν έδωσαν συμβατούς συνδέσμους.', 'Resolution': 'Ανάλυση', 'Dynamic range': 'Δυναμικό εύρος',
  'Audio': 'Ήχος', 'Subtitles': 'Υπότιτλοι', 'Unknown resolution': 'Άγνωστη ανάλυση', 'No HDR label': 'Χωρίς HDR', 'Audio unlabeled': 'Ήχος χωρίς ετικέτα', 'Unlabeled': 'Χωρίς ετικέτα',
  'RECOMMENDED': 'ΠΡΟΤΕΙΝΕΤΑΙ', 'Best': 'Καλύτερη', 'Higher': 'Υψηλότερη', "Can't play here": 'Δεν παίζει εδώ', 'Open with…': 'Άνοιγμα με…', 'Open in VLC': 'Άνοιγμα στο VLC',
  'Get VLC (free)': 'Λήψη VLC (δωρεάν)', 'VLC plays every format and loads your subtitles.': 'Το VLC παίζει κάθε μορφή και φορτώνει τους υπότιτλούς σας.',
  'Open AtlasMedia Player on Android to play provider streams.': 'Ανοίξτε το AtlasMedia Player στο Android για αναπαραγωγή ροών.', 'Not downloaded': 'Δεν έχει ληφθεί', 'Back to title': 'Πίσω στον τίτλο',
  // Downloads
  'Downloads': 'Λήψεις', 'Download': 'Λήψη', 'Downloaded': 'Έχει ληφθεί', 'Downloading': 'Λήψη', 'Downloading…': 'Λήψη…', 'Queued': 'Σε αναμονή', 'Paused': 'Σε παύση',
  'Failed': 'Απέτυχε', 'Complete': 'Ολοκληρώθηκε', 'Completed': 'Ολοκληρώθηκαν', 'Active': 'Ενεργές', 'Waiting…': 'Αναμονή…', 'Download progress': 'Πρόοδος λήψης',
  'Download activity': 'Δραστηριότητα λήψεων', 'Back to Downloads': 'Πίσω στις Λήψεις', 'Go to Downloads': 'Μετάβαση στις Λήψεις', 'On this device': 'Σε αυτή τη συσκευή',
  'Smart Downloads': 'Έξυπνες λήψεις', 'Download started': 'Η λήψη ξεκίνησε', 'Download deleted': 'Η λήψη διαγράφηκε', 'Deleted': 'Διαγράφηκε', 'Delete': 'Διαγραφή',
  'Delete download': 'Διαγραφή λήψης', 'Delete watched': 'Διαγραφή προβεβλημένων', 'Delete watched downloads': 'Διαγραφή προβεβλημένων λήψεων',
  'Delete watched downloads?': 'Διαγραφή προβεβλημένων λήψεων;', 'Delete watched episodes': 'Διαγραφή προβεβλημένων επεισοδίων', 'No watched downloads': 'Δεν υπάρχουν προβεβλημένες λήψεις',
  'Checking watch history…': 'Έλεγχος ιστορικού προβολής…', 'Couldn’t check watch history': 'Δεν ελέγχθηκε το ιστορικό προβολής',
  'Finished movies and episodes appear here when their watch status is known.': 'Οι ταινίες και τα επεισόδια που τελειώσατε εμφανίζονται εδώ.',
  'This removes offline files from this device. Your watch history stays saved.': 'Διαγράφονται τα αρχεία από τη συσκευή. Το ιστορικό προβολής μένει.',
  'Pause download': 'Παύση λήψης', 'Resume download': 'Συνέχιση λήψης', 'Cancel download': 'Ακύρωση λήψης', 'Remove': 'Αφαίρεση', 'Try again': 'Δοκιμάστε ξανά',
  'Start download': 'Έναρξη λήψης', 'Download to this device?': 'Λήψη σε αυτή τη συσκευή;', "Couldn't start the download": 'Η λήψη δεν ξεκίνησε',
  'Already downloaded': 'Έχει ήδη ληφθεί', 'Already downloading': 'Γίνεται ήδη λήψη', 'Nothing new to download': 'Τίποτα νέο για λήψη',
  'Best match for your quality setting': 'Η καλύτερη για τη ρύθμιση ποιότητας', 'Best quality for your settings, subtitles in your language': 'Καλύτερη ποιότητα για τις ρυθμίσεις σας, υπότιτλοι στη γλώσσα σας',
  'See every stream your sources returned': 'Δείτε όλες τις ροές από τις πηγές σας', 'No active downloads.': 'Δεν υπάρχουν ενεργές λήψεις.',
  'Completed downloads will appear here.': 'Οι ολοκληρωμένες λήψεις θα εμφανίζονται εδώ.', 'Movies and series you download appear here.': 'Οι ταινίες και οι σειρές που κατεβάζετε εμφανίζονται εδώ.',
  'Find something to download': 'Βρείτε κάτι για λήψη', 'Find more to download': 'Βρείτε περισσότερα για λήψη', 'Set up downloads': 'Ρύθμιση λήψεων',
  'Download with subtitles in your language and watch without internet.': 'Κατεβάστε με υπότιτλους στη γλώσσα σας και δείτε χωρίς internet.',
  'Downloads one after another': 'Λήψεις η μία μετά την άλλη', 'Available storage could not be read': 'Δεν διαβάστηκε ο διαθέσιμος χώρος', 'available for downloads': 'διαθέσιμα για λήψεις',
  'Use a shared download folder': 'Κοινόχρηστος φάκελος λήψεων', 'Optional. Android’s file access setting lets you see downloads in My Files.': 'Προαιρετικό. Με την πρόσβαση αρχείων του Android βλέπετε τις λήψεις στα Αρχεία μου.',
  'Enable download notifications': 'Ενεργοποίηση ειδοποιήσεων λήψης', 'See download progress in Android notifications.': 'Δείτε την πρόοδο στις ειδοποιήσεις του Android.',
  'Finish an episode and the next one downloads automatically.': 'Τελειώστε ένα επεισόδιο και το επόμενο κατεβαίνει αυτόματα.', 'Free up space once you finish an episode.': 'Ελευθερώστε χώρο όταν τελειώνετε ένα επεισόδιο.',
  'Turn on to download the next episode automatically.': 'Ενεργοποιήστε για αυτόματη λήψη του επόμενου επεισοδίου.', 'Check subtitles': 'Έλεγχος υποτίτλων',
  'Sync subtitles with the audio': 'Συγχρονισμός υποτίτλων με τον ήχο', 'Listens to the speech and fixes the timing': 'Ακούει την ομιλία και διορθώνει τον χρονισμό',
  'Checking subtitles — this takes a minute': 'Έλεγχος υποτίτλων — διαρκεί ένα λεπτό', 'Listening to the audio — this takes a few minutes': 'Ακρόαση του ήχου — διαρκεί λίγα λεπτά',
  'Generate AI subtitles': 'Δημιουργία υποτίτλων με AI', 'AI subtitles': 'Υπότιτλοι AI', 'No subtitles yet — search again': 'Δεν υπάρχουν υπότιτλοι — νέα αναζήτηση',
  'Translate the English subtitle on this tablet': 'Μετάφραση του αγγλικού υπότιτλου σε αυτό το tablet',
  'Translating on this tablet — you will get a notice when it is done': 'Μετάφραση σε αυτό το tablet — θα ειδοποιηθείτε όταν τελειώσει',
  'Maximum size': 'Μέγιστο μέγεθος', 'Prefer compatible files': 'Προτίμηση συμβατών αρχείων', 'Only pick what this device decodes in hardware.': 'Μόνο ό,τι αποκωδικοποιεί η συσκευή με υλικό.',
  'Best for this device': 'Η καλύτερη για αυτή τη συσκευή', 'Standard': 'Κανονική', 'Downloads faster, uses less storage': 'Πιο γρήγορη λήψη, λιγότερος χώρος',
  'Full HD, uses more storage': 'Full HD, περισσότερος χώρος', 'Recommended · picks the resolution that fills your screen': 'Προτείνεται · επιλέγει την ανάλυση της οθόνης σας',
  // Settings, account, sources, updates
  'Save': 'Αποθήκευση', 'Saved': 'Αποθηκεύτηκε', 'Cancel': 'Άκυρο', 'Close dialog': 'Κλείσιμο', 'Back': 'Πίσω', 'Version': 'Έκδοση', 'Build number': 'Αριθμός έκδοσης',
  'Build type': 'Τύπος έκδοσης', 'Build details': 'Στοιχεία έκδοσης', 'Build information': 'Πληροφορίες έκδοσης', 'Installed build': 'Εγκατεστημένη έκδοση', 'Release notes': 'Σημειώσεις έκδοσης',
  'About AtlasMedia Player': 'Σχετικά με το AtlasMedia Player', 'The installed version and Android build number are available here.': 'Εδώ θα βρείτε την έκδοση και τον αριθμό έκδοσης Android.',
  'Download and install': 'Λήψη και εγκατάσταση', 'Update failed': 'Η ενημέρωση απέτυχε', 'Confirm the installation on screen': 'Επιβεβαιώστε την εγκατάσταση στην οθόνη',
  'Allow “Install unknown apps” for AtlasMedia Player, come back and press again': 'Επιτρέψτε την «Εγκατάσταση άγνωστων εφαρμογών» για το AtlasMedia Player και πατήστε ξανά',
  'GitHub token for updates': 'Token GitHub για ενημερώσεις', 'GitHub token saved': 'Το token GitHub αποθηκεύτηκε', 'GitHub token removed': 'Το token GitHub αφαιρέθηκε',
  'Audio language': 'Γλώσσα ήχου', 'Audio language saved': 'Η γλώσσα ήχου αποθηκεύτηκε', 'Subtitle languages': 'Γλώσσες υποτίτλων', 'Subtitle sources': 'Πηγές υποτίτλων',
  'Download sources': 'Πηγές λήψεων', 'Download source': 'Πηγή λήψης', 'Manage sources': 'Διαχείριση πηγών', 'Library account': 'Λογαριασμός βιβλιοθήκης',
  'Connect library account': 'Σύνδεση λογαριασμού βιβλιοθήκης', 'Connect account': 'Σύνδεση λογαριασμού', 'Account email': 'Email λογαριασμού', 'Password': 'Κωδικός',
  'Show password': 'Εμφάνιση κωδικού', 'Hide password': 'Απόκρυψη κωδικού', 'Sign out': 'Αποσύνδεση', 'Connecting…': 'Σύνδεση…',
  'Sync now': 'Συγχρονισμός τώρα', 'Syncing…': 'Συγχρονισμός…', 'Addons sync automatically': 'Τα πρόσθετα συγχρονίζονται αυτόματα', 'Test links': 'Έλεγχος συνδέσμων', 'Test': 'Δοκιμή',
  'Settings server': 'Διακομιστής ρυθμίσεων', 'Backup folder': 'Φάκελος αντιγράφων ασφαλείας', 'Enroll this device': 'Εγγραφή αυτής της συσκευής',
  'Looking for a settings server': 'Αναζήτηση διακομιστή ρυθμίσεων', 'Leave blank to find the server on this network.': 'Αφήστε το κενό για αναζήτηση διακομιστή στο δίκτυο.',
  'Restore this device’s backup': 'Επαναφορά αντιγράφου αυτής της συσκευής', 'Device settings backed up': 'Αποθηκεύτηκε αντίγραφο των ρυθμίσεων της συσκευής',
  'Device settings synchronized': 'Οι ρυθμίσεις της συσκευής συγχρονίστηκαν', 'Device settings restored': 'Οι ρυθμίσεις της συσκευής επαναφέρθηκαν',
  'Testing…': 'Δοκιμή…', 'Manual links': 'Χειροκίνητοι σύνδεσμοι', 'Addons, one manifest link per line.': 'Πρόσθετα, ένας σύνδεσμος manifest ανά γραμμή.',
  'Your password goes only to the account service. This app keeps your sign-in token.': 'Ο κωδικός πηγαίνει μόνο στην υπηρεσία λογαριασμού. Η εφαρμογή κρατά μόνο το token σύνδεσης.',
  'Sign in to import your addons': 'Συνδεθείτε για εισαγωγή των πρόσθετων', 'Sign out of your library account?': 'Αποσύνδεση από τον λογαριασμό βιβλιοθήκης;', 'Sign out? Imported addons will be removed (downloads stay).': 'Αποσύνδεση; Τα πρόσθετα θα αφαιρεθούν (οι λήψεις μένουν).',
  'No stream or subtitle addons found in this account.': 'Δεν βρέθηκαν πρόσθετα ροών ή υποτίτλων σε αυτόν τον λογαριασμό.', 'Connect your account and check for download sources.': 'Συνδέστε τον λογαριασμό και ελέγξτε τις πηγές λήψεων.',
  'Account connected. Retry source sync in Account & sources.': 'Ο λογαριασμός συνδέθηκε. Ξαναδοκιμάστε τον συγχρονισμό στο Λογαριασμός & πηγές.', 'Include keywords': 'Λέξεις που περιλαμβάνονται', 'Exclude keywords': 'Λέξεις που εξαιρούνται',
  'Keyboard navigation': 'Πλοήγηση με πλήκτρα', 'Use the arrows to move between controls. Press Left at the edge of a row for the main menu, Enter to open, and Escape to close.': 'Τα βέλη μετακινούν την επιλογή. Αριστερά στην άκρη ανοίγει το μενού, Enter ανοίγει, Escape κλείνει.',
  'Episode notification settings': 'Ρυθμίσεις ειδοποιήσεων επεισοδίων', 'Android media library and player': 'Βιβλιοθήκη πολυμέσων και πρόγραμμα αναπαραγωγής Android',
  'For formats the built-in player can\'t play': 'Για μορφές που δεν παίζει το ενσωματωμένο πρόγραμμα', 'Automatic': 'Αυτόματα', 'English': 'Αγγλικά', 'Greek': 'Ελληνικά',
  'Off': 'Ανενεργό', 'Experimental': 'Πειραματικό', 'Development': 'Ανάπτυξη', 'Unavailable': 'Μη διαθέσιμο', 'Not checked': 'Δεν ελέγχθηκε', 'Unable to load page': 'Η σελίδα δεν φορτώθηκε',
  'When to translate': 'Πότε γίνεται μετάφραση', 'Only when I ask': 'Μόνο όταν το ζητώ', 'Never translate on this tablet.': 'Ποτέ μετάφραση σε αυτό το tablet.',
  'After a download, if the Pi has no Greek subtitle (or is off), translate here.': 'Μετά από λήψη, αν το Pi δεν έχει ελληνικό υπότιτλο (ή είναι κλειστό), μετάφραση εδώ.',
  'Add a provider': 'Προσθήκη παρόχου', 'Add to list': 'Προσθήκη στη λίστα', 'API key': 'Κλειδί API', 'Model name': 'Όνομα μοντέλου', 'Test local model': 'Δοκιμή τοπικού μοντέλου',
  'Local model (always first)': 'Τοπικό μοντέλο (πάντα πρώτο)', 'Own server': 'Δικός σας server',
  'Enter an API key first.': 'Βάλτε πρώτα κλειδί API.',
  'Discover includes US movie and series catalogs from eight streaming services.': 'Η Ανακάλυψη περιλαμβάνει καταλόγους ΗΠΑ από οκτώ υπηρεσίες streaming.',
  // Player choices and menu
  'Travel': 'Ταξίδι', 'Prepare for trip': 'Προετοιμασία για ταξίδι', "Downloads the next 3 episodes of every series you're watching, and movies in progress.": 'Κατεβάζει τα επόμενα 3 επεισόδια κάθε σειράς που βλέπετε και τις ταινίες σε εξέλιξη.',
  'Download on Wi-Fi only': 'Λήψη μόνο μέσω Wi-Fi', 'Downloads wait while you are on mobile data or a hotspot.': 'Οι λήψεις περιμένουν όσο είστε σε δεδομένα κινητής ή hotspot.',
  'Download overnight': 'Λήψη τη νύχτα', 'Queued downloads start only during the night hours below.': 'Οι λήψεις ξεκινούν μόνο τις νυχτερινές ώρες παρακάτω.',
  'Night starts': 'Έναρξη νύχτας', 'Night ends': 'Λήξη νύχτας', 'Storage limit': 'Όριο χώρου', 'No limit': 'Χωρίς όριο',
  'Downloads wait once AtlasMedia Player uses this much space.': 'Οι λήψεις περιμένουν όταν το AtlasMedia Player φτάσει αυτόν τον χώρο.', 'Waiting for Wi-Fi': 'Αναμονή για Wi-Fi',
  'Server address': 'Διεύθυνση server', 'Access token': 'Token πρόσβασης', 'Device name': 'Όνομα συσκευής', 'Send a test event': 'Αποστολή δοκιμαστικού συμβάντος',
  'Home Assistant received the test event': 'Το Home Assistant έλαβε το δοκιμαστικό συμβάν', 'For example http://192.168.1.10:8123': 'Για παράδειγμα http://192.168.1.10:8123',
  'Shown in the events, e.g. Living Room TV': 'Εμφανίζεται στα συμβάντα, π.χ. TV σαλονιού',
  'A long-lived access token from your Home Assistant profile. Stored on this device only; leave empty to remove.': 'Token μακράς διάρκειας από το προφίλ σας στο Home Assistant. Αποθηκεύεται μόνο σε αυτή τη συσκευή· αφήστε κενό για αφαίρεση.',
  'If the browser says it can’t open the 127.0.0.1 page, copy the whole address from the browser’s address bar and paste it here.': 'Αν ο browser λέει ότι δεν μπορεί να ανοίξει τη σελίδα 127.0.0.1, αντιγράψτε ολόκληρη τη διεύθυνση από τη γραμμή διευθύνσεων και επικολλήστε την εδώ.',
  'Voice search': 'Φωνητική αναζήτηση', 'Menu': 'Μενού', 'Close': 'Κλείσιμο', 'ON': 'ΕΝΕΡΓΟ', 'OFF': 'ΑΝΕΝΕΡΓΟ',
  // AtlasMedia Server: connection and pairing
  'Connect your AtlasMedia Server': 'Σύνδεση με τον AtlasMedia Server', 'Connect server': 'Σύνδεση server', 'Server connected': 'Ο server συνδέθηκε',
  'Server & sources': 'Server και πηγές', 'Manage sources': 'Διαχείριση πηγών', 'Pair with your AtlasMedia Server to see upcoming episodes from saved series.': 'Συνδέστε τη συσκευή με τον AtlasMedia Server για να βλέπετε τα επόμενα επεισόδια των σειρών σας.',
  'Pair this player with your AtlasMedia Server to see your library, resume shows, and find the next episode.': 'Συνδέστε αυτή τη συσκευή με τον AtlasMedia Server για να βλέπετε τη βιβλιοθήκη σας, να συνεχίζετε σειρές και να βρίσκετε το επόμενο επεισόδιο.',
  'Add your AtlasMedia Server': 'Προσθέστε τον AtlasMedia Server σας',
  'Enter its address on your home network (for example 192.168.1.10) or its Home Assistant Cloud address. Your library and watch history live there.': 'Πληκτρολογήστε τη διεύθυνσή του στο οικιακό δίκτυο (π.χ. 192.168.1.10) ή τη διεύθυνση Home Assistant Cloud. Εκεί βρίσκονται η βιβλιοθήκη και το ιστορικό προβολών σας.',
  'Server address': 'Διεύθυνση server', 'Connect': 'Σύνδεση', 'Connecting…': 'Σύνδεση…', 'Add another address for this server': 'Προσθήκη άλλης διεύθυνσης για αυτόν τον server',
  'Pair this player': 'Σύζευξη συσκευής', 'Pair again': 'Νέα σύζευξη', 'Check connection': 'Έλεγχος σύνδεσης', 'Sign out': 'Αποσύνδεση',
  'Export diagnostics': 'Εξαγωγή διαγνωστικών', 'Remove server': 'Αφαίρεση server', 'Remove': 'Αφαίρεση', 'Sync': 'Συγχρονισμός', 'Up to date': 'Ενημερωμένο',
  'In use': 'Σε χρήση', 'Reachable': 'Προσβάσιμη', 'Not checked yet': 'Δεν έχει ελεγχθεί', 'your profile': 'το προφίλ σας',
  'Pair this player to use your library and watch history. Nothing is typed on the TV: scan the code with your phone and approve.': 'Συνδέστε αυτή τη συσκευή για να χρησιμοποιείτε τη βιβλιοθήκη και το ιστορικό σας. Δεν πληκτρολογείτε τίποτα στην τηλεόραση: σαρώστε τον κωδικό με το κινητό και εγκρίνετε.',
  'Getting a pairing code…': 'Λήψη κωδικού σύζευξης…', 'Scan with your phone': 'Σαρώστε με το κινητό', 'Or open': 'Ή ανοίξτε το', 'and enter': 'και πληκτρολογήστε',
  'Approve on this device': 'Έγκριση σε αυτή τη συσκευή', 'Cancel': 'Ακύρωση', 'This code expired. Choose': 'Ο κωδικός έληξε. Επιλέξτε', 'to get a new one.': 'για νέο κωδικό.',
  'Sign this player out of your AtlasMedia Server? It stops syncing until you pair it again.': 'Αποσύνδεση της συσκευής από τον AtlasMedia Server; Ο συγχρονισμός σταματά μέχρι να γίνει νέα σύζευξη.',
  'Remove this server from the player?': 'Αφαίρεση αυτού του server από τη συσκευή;',
  'Your server session ended. Pair this player again.': 'Η σύνδεση με τον server έληξε. Κάντε ξανά σύζευξη.', 'Your AtlasMedia Server is not reachable.': 'Ο AtlasMedia Server δεν είναι προσβάσιμος.',
  'Pair this player with your AtlasMedia Server first.': 'Κάντε πρώτα σύζευξη με τον AtlasMedia Server.', 'Add your AtlasMedia Server first.': 'Προσθέστε πρώτα τον AtlasMedia Server.',
  // Watchlist, favorites, ratings, notifications
  'Watchlist': 'Λίστα παρακολούθησης', 'On Watchlist': 'Στη λίστα', 'Your Watchlist': 'Η λίστα παρακολούθησής σας', 'Favorite': 'Αγαπημένο',
  'Add to favorites': 'Στα αγαπημένα', 'Rate': 'Βαθμολογία', 'Remove rating': 'Αφαίρεση βαθμολογίας', 'Rating removed': 'Η βαθμολογία αφαιρέθηκε',
  'Added to your Watchlist': 'Προστέθηκε στη λίστα παρακολούθησης', 'Removed from your Watchlist': 'Αφαιρέθηκε από τη λίστα παρακολούθησης',
  'Added to favorites': 'Προστέθηκε στα αγαπημένα', 'Removed from favorites': 'Αφαιρέθηκε από τα αγαπημένα', 'Rating out of 10': 'Βαθμολογία στα 10',
  'Kept on your AtlasMedia Server, for this profile only.': 'Αποθηκεύεται στον AtlasMedia Server, μόνο για αυτό το προφίλ.',
  'New episodes': 'Νέα επεισόδια', 'Notifications': 'Ειδοποιήσεις', 'Mark all as read': 'Όλα ως διαβασμένα', 'All caught up': 'Είστε ενημερωμένοι',
  'Nothing new. New episodes of series in your library show up here.': 'Τίποτα νέο. Τα νέα επεισόδια των σειρών της βιβλιοθήκης σας εμφανίζονται εδώ.',
  'Preferred source languages': 'Προτιμώμενες γλώσσες πηγής',
  // Remote addresses and certificates
  'Addresses': 'Διευθύνσεις', 'Home network address': 'Διεύθυνση οικιακού δικτύου', 'Remote address (DynDNS name or public IP, HTTPS)': 'Απομακρυσμένη διεύθυνση (όνομα DynDNS ή δημόσια IP, HTTPS)',
  'Add': 'Προσθήκη', 'Home network': 'Οικιακό δίκτυο', 'Home Assistant Cloud': 'Home Assistant Cloud', 'Remote': 'Απομακρυσμένη', 'In use': 'Σε χρήση', 'Connected': 'Συνδεδεμένη',
  'Forget certificate': 'Διαγραφή πιστοποιητικού', 'Certificate not trusted or changed': 'Μη έμπιστο ή αλλαγμένο πιστοποιητικό',
  'The player uses your home network address when it answers and switches to a remote address on its own when you are away.': 'Η συσκευή χρησιμοποιεί τη διεύθυνση του οικιακού δικτύου όταν απαντά και περνά μόνη της σε απομακρυσμένη διεύθυνση όταν είστε εκτός σπιτιού.',
  'At home, enter its address on your network (for example 192.168.1.10). Away from home, use its Home Assistant Cloud address, or a DynDNS name or public IP with its HTTPS port (for example myhome.dyndns.org:8443). Your library and watch history live there.': 'Στο σπίτι, πληκτρολογήστε τη διεύθυνσή του στο δίκτυό σας (π.χ. 192.168.1.10). Εκτός σπιτιού, χρησιμοποιήστε τη διεύθυνση Home Assistant Cloud ή ένα όνομα DynDNS ή δημόσια IP με τη θύρα HTTPS (π.χ. myhome.dyndns.org:8443). Εκεί βρίσκονται η βιβλιοθήκη και το ιστορικό σας.',
  'Trust this server’s certificate?': 'Να θεωρηθεί έμπιστο το πιστοποιητικό του server;', 'They match, trust it': 'Ταιριάζουν, έμπιστο', 'Certificate fingerprint': 'Αποτύπωμα πιστοποιητικού',
  'Forget the trusted certificate for this address? The player asks again the next time you add it.': 'Διαγραφή του έμπιστου πιστοποιητικού για αυτή τη διεύθυνση; Θα ερωτηθείτε ξανά την επόμενη φορά που θα την προσθέσετε.',
  'The certificate changed while you were checking it. Try again.': 'Το πιστοποιητικό άλλαξε ενώ το ελέγχατε. Δοκιμάστε ξανά.', 'Use https for addresses outside your home network.': 'Χρησιμοποιήστε https για διευθύνσεις εκτός οικιακού δικτύου.',
  'Used only when no subtitle in your subtitle language is found in the video, in your downloads or on OpenSubtitles. These languages only set the order, they never limit it: a subtitle made for this exact release is preferred, then one with the same frame rate, then this order, then any other language.': 'Χρησιμοποιείται μόνο όταν δεν βρεθεί υπότιτλος στη γλώσσα σας στο βίντεο, στις λήψεις ή στο OpenSubtitles. Οι γλώσσες αυτές ορίζουν μόνο τη σειρά, δεν αποκλείουν καμία: προτιμάται υπότιτλος φτιαγμένος για τη συγκεκριμένη έκδοση, μετά ένας με τον ίδιο ρυθμό καρέ, μετά αυτή η σειρά και τέλος οποιαδήποτε άλλη γλώσσα.',
  'Any available language is used, best match first.': 'Χρησιμοποιείται οποιαδήποτε διαθέσιμη γλώσσα, με την καλύτερη αντιστοιχία πρώτα.',
  'Your preferred languages first, then any other language. Also shown while the first part is being translated.': 'Πρώτα οι προτιμώμενες γλώσσες σας, μετά οποιαδήποτε άλλη. Εμφανίζεται και όσο μεταφράζεται το πρώτο μέρος.',
  'Use a local model': 'Χρήση τοπικού μοντέλου',
  'On: it is tried first, before the AI providers below.': 'Ενεργό: δοκιμάζεται πρώτο, πριν από τους παρόχους AI παρακάτω.',
  'Off: only the AI providers below are used.': 'Ανενεργό: χρησιμοποιούνται μόνο οι πάροχοι AI παρακάτω.',
  'Local model · always first': 'Τοπικό μοντέλο · πάντα πρώτο',
  'Server address, for example http://192.168.1.10:1234/v1': 'Διεύθυνση server, π.χ. http://192.168.1.10:1234/v1',
  'Local model': 'Τοπικό μοντέλο',
  'Stream source: AIOStreams (ElfHosted)': 'Πηγή streams: AIOStreams (ElfHosted)',
  '1. Set up AIOStreams at ElfHosted': '1. Ρύθμιση του AIOStreams στο ElfHosted',
  '2. Paste its install link here': '2. Επικόλληση του συνδέσμου εγκατάστασης εδώ',
  'AIOStreams install link': 'Σύνδεσμος εγκατάστασης AIOStreams',
  'Open ElfHosted AIOStreams': 'Άνοιγμα ElfHosted AIOStreams',
  'AIOStreams is managed by AtlasMedia Server. Change it in Home Assistant under AtlasMedia Server settings. Stream rules still apply on this device.': 'Το AIOStreams ρυθμίζεται κεντρικά στον AtlasMedia Server μέσω του Home Assistant. Οι κανόνες ροών αυτής της συσκευής εξακολουθούν να ισχύουν.',
  'Waiting for AtlasMedia Server': 'Αναμονή για τον AtlasMedia Server',
  'Connected through AtlasMedia Server': 'Σύνδεση μέσω AtlasMedia Server',
  'Library, Discover and playback controls use the paired connection.': 'Η βιβλιοθήκη, η ανακάλυψη και η αναπαραγωγή λειτουργούν μέσω της συζευγμένης σύνδεσης.',
  'Test source': 'Δοκιμή πηγής',
  'Save source': 'Αποθήκευση πηγής',
  'Remove source': 'Αφαίρεση πηγής',
  'Source saved': 'Η πηγή αποθηκεύτηκε',
  'Source removed': 'Η πηγή αφαιρέθηκε',
  'Copy the manifest link AIOStreams shows after you install (stremio:// links work too). Typing is easier from a phone: see Settings › General.': 'Αντιγράψτε τον σύνδεσμο manifest που δείχνει το AIOStreams μετά την εγκατάσταση (δουλεύουν και σύνδεσμοι stremio://). Η πληκτρολόγηση είναι ευκολότερη από κινητό: δείτε Ρυθμίσεις › Γενικά.',
  'MetaData TMDB': 'MetaData TMDB',
  'Add titles': 'Προσθήκη τίτλων',
  'Search for a movie or series': 'Αναζήτηση ταινίας ή σειράς',
  'Open': 'Άνοιγμα',
  'Already added': 'Έχει ήδη προστεθεί',
  'Searching…': 'Αναζήτηση…',
  'No titles yet. Search above to add some.': 'Δεν υπάρχουν τίτλοι ακόμη. Αναζητήστε παραπάνω για να προσθέσετε.',
  'No categories yet. Choose “New category” to create one.': 'Δεν υπάρχουν κατηγορίες ακόμη. Επιλέξτε «Νέα κατηγορία» για να δημιουργήσετε μία.',
  'Add titles with “Titles” on the Categories page, or with “Add to category” on any movie or series page.': 'Προσθέστε τίτλους με «Τίτλοι» στη σελίδα Κατηγορίες ή με «Προσθήκη σε κατηγορία» σε οποιαδήποτε ταινία ή σειρά.',
  'When no stream passes the limits': 'Όταν καμία ροή δεν περνά τα όρια',
  'Resolution, size, required words and audio. Exclusions, blocked groups and left-out words are always enforced, also on AIOStreams results.': 'Ανάλυση, μέγεθος, απαιτούμενες λέξεις και ήχος. Οι εξαιρέσεις, οι αποκλεισμένες ομάδες και οι λέξεις που αποκλείονται ισχύουν πάντα, και στα αποτελέσματα του AIOStreams.',
  'Set up AIOStreams here': 'Ρύθμιση AIOStreams εδώ',
  'Change AIOStreams setup': 'Αλλαγή ρύθμισης AIOStreams',
  'Set up AIOStreams': 'Ρύθμιση AIOStreams',
  'Opens AIOStreams at ElfHosted in the player. Add your debrid service and the stream add-ons you want, then press Install at the end: AtlasMedia saves the link by itself.': 'Ανοίγει το AIOStreams του ElfHosted μέσα στην εφαρμογή. Προσθέστε την υπηρεσία debrid και τα πρόσθετα ροών που θέλετε και πατήστε Install στο τέλος: το AtlasMedia αποθηκεύει μόνο του τον σύνδεσμο.',
  'Or set it up on a phone or computer': 'Ή ρυθμίστε το από κινητό ή υπολογιστή',
  'AIOStreams finds the streams; AtlasMedia still applies your stream rules to every result.': 'Το AIOStreams βρίσκει τις ροές· το AtlasMedia εφαρμόζει τους κανόνες ροών σας σε κάθε αποτέλεσμα.',
  'Looking for your AtlasMedia Server on this network…': 'Αναζήτηση του AtlasMedia Server στο δίκτυο…',
  'No AtlasMedia Server found on this network. Enter its address below.': 'Δεν βρέθηκε AtlasMedia Server στο δίκτυο. Πληκτρολογήστε τη διεύθυνσή του παρακάτω.',
  'Remote address (DynDNS name or public IP, HTTPS). Added by itself once the server has one set up.': 'Απομακρυσμένη διεύθυνση (όνομα DynDNS ή δημόσια IP, HTTPS). Προστίθεται μόνη της όταν ο server έχει ρυθμίσει μία.',
  'Stream source: AIOStreams': 'Πηγή streams: AIOStreams',
  'AIOStreams instance address': 'Διεύθυνση υπηρεσίας AIOStreams',
  "Opens that instance's setup page in the player. Add your debrid service and the stream add-ons you want, then press Install at the end: AtlasMedia saves the link by itself.": 'Ανοίγει τη σελίδα ρύθμισης της υπηρεσίας μέσα στην εφαρμογή. Προσθέστε την υπηρεσία debrid και τα πρόσθετα ροών που θέλετε και πατήστε Install στο τέλος: το AtlasMedia αποθηκεύει μόνο του τον σύνδεσμο.',
  'Set it up on its own page': 'Ρύθμιση στη δική της σελίδα',
  "Open that instance's page (a QR code appears once you enter its address), set it up and install, then paste the install link below (stremio:// links work too). Typing is easier from a phone: see Settings › General.": 'Ανοίξτε τη σελίδα της υπηρεσίας (εμφανίζεται κωδικός QR μόλις πληκτρολογήσετε τη διεύθυνση), ρυθμίστε και εγκαταστήστε, μετά επικολλήστε τον σύνδεσμο εγκατάστασης παρακάτω (δουλεύουν και σύνδεσμοι stremio://). Η πληκτρολόγηση είναι ευκολότερη από κινητό: δείτε Ρυθμίσεις › Γενικά.',
  'Open setup page': 'Άνοιγμα σελίδας ρύθμισης',
  'Enter the https address of an AIOStreams instance.': 'Πληκτρολογήστε τη διεύθυνση https μιας υπηρεσίας AIOStreams.',
  "AtlasMedia has no sources of its own. It plays what your AIOStreams instance finds, and applies your stream rules to every result. Any AIOStreams instance works: a public one, for example ElfHosted's, or your own.": 'Το AtlasMedia δεν έχει δικές του πηγές. Παίζει ό,τι βρίσκει η υπηρεσία AIOStreams σας και εφαρμόζει τους κανόνες ροών σας σε κάθε αποτέλεσμα. Δουλεύει με οποιαδήποτε υπηρεσία AIOStreams: μια δημόσια, π.χ. του ElfHosted, ή τη δική σας.',
}));
const EL_RULES = [
  [/^Found: (.+)$/, 'Βρέθηκε: $1'], [/^Home Assistant at (.+)$/, 'Home Assistant στο $1'],
  [/^(\d+) titles? in (.+)$/, '$1 τίτλοι στην κατηγορία $2'],
  [/^Downloading… (\d+)%$/, 'Λήψη… $1%'], [/^Paused · (\d+)%$/, 'Σε παύση · $1%'], [/^Next: (S\d+E\d+)$/, 'Επόμενο: $1'], [/^(\d+)% watched$/, '$1% προβλήθηκε'],
  [/^Play (S\d+E\d+)$/, 'Αναπαραγωγή $1'], [/^Resume (S\d+E\d+)$/, 'Συνέχεια $1'], [/^No results for “(.*)”$/, 'Κανένα αποτέλεσμα για «$1»'],
  [/^(\d+) titles?$/, '$1 τίτλοι'], [/^Download season \((\d+)\)$/, 'Λήψη κύκλου ($1)'], [/^Download unwatched \((\d+)\)$/, 'Λήψη όσων δεν προβλήθηκαν ($1)'],
  [/^Downloading (\d+) episodes?$/, 'Λήψη $1 επεισοδίων'], [/^Delete (\d+) watched downloads? · (.+)$/, 'Διαγραφή $1 προβεβλημένων λήψεων · $2'],
  [/^Used · (.+)$/, 'Σε χρήση · $1'], [/^Free · (.+)$/, 'Ελεύθερα · $1'], [/^Recommended · (.+)$/, 'Προτείνεται · $1'], [/^Signed in as (.+)$/, 'Συνδεδεμένος ως $1'],
  [/^You have the latest version \((.+)\)$/, 'Έχετε την τελευταία έκδοση ($1)'], [/^AtlasMedia Player (.+) is available$/, 'Διαθέσιμο το AtlasMedia Player $1'],
  [/^Synced: (\d+) download, (\d+) subtitle source\(s\)$/, 'Συγχρονίστηκαν: $1 πηγές λήψεων, $2 πηγές υποτίτλων'], [/^(\d+) min ago$/, 'πριν $1 λεπτά'], [/^(\d+) h ago$/, 'πριν $1 ώρες'],
  [/^Downloading in (.+)$/, 'Λήψη σε $1'], [/^Downloading$/, 'Λήψη'], [/^Coming (.+)$/, 'Έρχεται $1'], [/^Season (\d+)$/, 'Κύκλος $1'],
  [/^Waiting for the night window \((.+)\)$/, 'Αναμονή για τις νυχτερινές ώρες ($1)'], [/^Storage limit reached \((.+)\)$/, 'Συμπληρώθηκε το όριο χώρου ($1)'],
  [/^Preparing for the trip: (\d+) downloads queued$/, 'Προετοιμασία ταξιδιού: $1 λήψεις σε αναμονή'],
  [/^Wrong PIN\.$/, 'Λάθος PIN.'],
  [/^Subscription availability in (.+) from JustWatch\.$/, 'Διαθέσιμο με συνδρομή ($1), σύμφωνα με το JustWatch.'],
  [/^Checking for instant links… (\d+) of (\d+)$/, 'Έλεγχος για άμεσους συνδέσμους… $1 από $2'],
  [/^(\d+) of (\d+) titles have an instant link$/, '$1 από $2 τίτλους έχουν άμεσο σύνδεσμο'],
  [/^None of the titles checked so far is cached by your debrid service\. Load more to check further, or turn off Instant only to see them all\.$/, 'Κανένας από τους τίτλους που ελέγχθηκαν δεν είναι στην cache της υπηρεσίας debrid. Πατήστε Περισσότερα για έλεγχο κι άλλων ή απενεργοποιήστε το Μόνο άμεσα για να τους δείτε όλους.'],
  [/^None of the titles checked so far is cached by your debrid service\. Turn off Instant only to see them all\.$/, 'Κανένας από τους τίτλους που ελέγχθηκαν δεν είναι στην cache της υπηρεσίας debrid. Απενεργοποιήστε το Μόνο άμεσα για να τους δείτε όλους.'], [/^Too many wrong tries\. Try again in (\d+) s\.$/, 'Πολλές λάθος προσπάθειες. Δοκιμάστε ξανά σε $1 δευτ.'],
  [/^Enter the current PIN first\.$/, 'Πληκτρολογήστε πρώτα το τρέχον PIN.'], [/^The PIN must be 4 digits\.$/, 'Το PIN πρέπει να έχει 4 ψηφία.'],
  [/^Your rating (.+)$/, 'Η βαθμολογία σας $1'], [/^Rated (.+)$/, 'Βαθμολογήθηκε $1'], [/^Rate (.+)$/, 'Βαθμολογία: $1'], [/^Current rating: (.+)\.$/, 'Τρέχουσα βαθμολογία: $1.'],
  [/^(\d+) out of 10$/, '$1 στα 10'], [/^Notifications, (\d+) new$/, 'Ειδοποιήσεις, $1 νέες'], [/^Paired as (.+)$/, 'Συνδέθηκε ως $1'],
  [/^This code expires in (.+)$/, 'Ο κωδικός λήγει σε $1'], [/^(\d+) changes? waiting to be sent$/, '$1 αλλαγές σε αναμονή αποστολής'],
  [/^(.+) · your library and watch history sync with this server\.$/, '$1 · η βιβλιοθήκη και το ιστορικό σας συγχρονίζονται με αυτόν τον server.'],
  [/^Home network · (.+)$/, 'Οικιακό δίκτυο · $1'], [/^(.+) uses its own certificate instead of one from a public authority\. Check that this fingerprint is the same as the one in your AtlasMedia Server’s settings\. If it is, the player trusts only this certificate for this address, and refuses it if it ever changes\.$/, 'Το $1 χρησιμοποιεί δικό του πιστοποιητικό αντί για πιστοποιητικό δημόσιας αρχής. Ελέγξτε ότι το αποτύπωμα είναι ίδιο με αυτό στις ρυθμίσεις του AtlasMedia Server. Αν ναι, η συσκευή εμπιστεύεται μόνο αυτό το πιστοποιητικό για αυτή τη διεύθυνση και το απορρίπτει αν αλλάξει ποτέ.'], [/^Remote · (.+)$/, 'Απομακρυσμένη · $1'], [/^Own certificate \(pinned\) · (.+)$/, 'Δικό του πιστοποιητικό (καρφιτσωμένο) · $1'],
  [/^(S\d+E\d+) · (.+) is out$/, '$1 · Κυκλοφόρησε το «$2»'],
  [/^This app is not in My Apps\.$/, 'Η εφαρμογή δεν υπάρχει στις εφαρμογές μου.'], [/^This app is not installed on this device\.$/, 'Η εφαρμογή δεν είναι εγκατεστημένη σε αυτή τη συσκευή.'],
];
function translateText(value) {
  const key = value.trim();
  if (!key || !/[A-Za-z]/.test(key)) return null;
  let out = EL_TEXT.get(key);
  if (out === undefined) for (const [re, rep] of EL_RULES) { if (re.test(key)) { out = key.replace(re, rep); break; } }
  if (out === undefined && key.includes(' · ')) {
    // "Popular series · 2026": translate each part on its own.
    const parts = key.split(' · '); const done = parts.map((p) => EL_TEXT.get(p) ?? p);
    if (done.some((p, i) => p !== parts[i])) out = done.join(' · ');
  }
  return out === undefined || out === key ? null : value.replace(key, out);
}
function translateNode(node) {
  if (UI_LANG !== 'el' || !node) return;
  if (node.nodeType === 3) {
    const v = translateText(node.nodeValue); if (v !== null) node.nodeValue = v; return;
  }
  if (node.nodeType !== 1 || /^(SCRIPT|STYLE|TEXTAREA)$/.test(node.tagName)) return;
  const walker = document.createTreeWalker(node, NodeFilter.SHOW_ELEMENT | NodeFilter.SHOW_TEXT);
  for (let n = node; n; n = walker.nextNode()) {
    if (n.nodeType === 3) {
      if (n.parentElement && /^(SCRIPT|STYLE|TEXTAREA)$/.test(n.parentElement.tagName)) continue;
      const v = translateText(n.nodeValue); if (v !== null) n.nodeValue = v;
    } else for (const a of ['aria-label', 'title', 'placeholder']) {
      const val = n.getAttribute(a); if (!val) continue;
      const v = translateText(val); if (v !== null) n.setAttribute(a, v);
    }
  }
}
new MutationObserver((changes) => {
  if (UI_LANG !== 'el') return;
  for (const c of changes) {
    if (c.type === 'characterData') translateNode(c.target);
    else if (c.type === 'attributes') { const val = c.target.getAttribute(c.attributeName); const v = val && translateText(val); if (v) c.target.setAttribute(c.attributeName, v); }
    else c.addedNodes.forEach(translateNode);
  }
}).observe(document.documentElement, { childList: true, subtree: true, characterData: true, attributes: true, attributeFilter: ['aria-label', 'title', 'placeholder'] });

// Title sheet shared by every poster (Home, Discover, Search, Library).
Object.assign(I18N.en, {
  TYPE_MOVIE: 'Movie', TYPE_SERIES: 'Series', CHOOSE_EPISODE: 'Choose an episode', MOVIE_DETAILS: 'Movie details',
  SHEET_SEASONS: '{{s}} seasons · {{e}} episodes', SHEET_FROM_DEVICE: 'From this device', SHEET_BEST_STREAM: 'Best stream for your settings',
  SHEET_CHOOSE_STREAM_DESC: 'See every source, quality and language', SHEET_FILE_DESC: 'Subtitles, open with another player, delete',
  SHEET_DOWNLOAD_DESC: 'Best quality for your settings, subtitles in your language', SHEET_QUALITY_DESC: 'Pick the file to download',
  SHEET_DOWNLOAD_NEXT: 'Download next {{n}} unwatched', SHEET_DOWNLOAD_ALL: 'Download all {{n}} unwatched', SHEET_ONE_BY_ONE: 'Downloads one after another',
  SHEET_DISMISS: 'Dismiss from Continue watching', SHEET_DETAILS_DESC: 'Cast, credits and every option', SEARCH_RESULTS: 'Results ({{n}})',
});
Object.assign(I18N.el, {
  TYPE_MOVIE: 'Ταινία', TYPE_SERIES: 'Σειρά', CHOOSE_EPISODE: 'Επιλογή επεισοδίου', MOVIE_DETAILS: 'Λεπτομέρειες ταινίας',
  SHEET_SEASONS: '{{s}} κύκλοι · {{e}} επεισόδια', SHEET_FROM_DEVICE: 'Από αυτή τη συσκευή', SHEET_BEST_STREAM: 'Η καλύτερη ροή για τις ρυθμίσεις σας',
  SHEET_CHOOSE_STREAM_DESC: 'Όλες οι πηγές, ποιότητες και γλώσσες', SHEET_FILE_DESC: 'Υπότιτλοι, άνοιγμα με άλλο πρόγραμμα, διαγραφή',
  SHEET_DOWNLOAD_DESC: 'Καλύτερη ποιότητα για τις ρυθμίσεις σας, υπότιτλοι στη γλώσσα σας', SHEET_QUALITY_DESC: 'Επιλέξτε το αρχείο για λήψη',
  SHEET_DOWNLOAD_NEXT: 'Λήψη των επόμενων {{n}} που δεν προβλήθηκαν', SHEET_DOWNLOAD_ALL: 'Λήψη και των {{n}} που δεν προβλήθηκαν', SHEET_ONE_BY_ONE: 'Λήψη ένα-ένα',
  SHEET_DISMISS: 'Αφαίρεση από τη Συνέχιση παρακολούθησης', SHEET_DETAILS_DESC: 'Ηθοποιοί, συντελεστές και όλες οι επιλογές', SEARCH_RESULTS: 'Αποτελέσματα ({{n}})',
});

// Cast and crew pages.
Object.assign(I18N.en, {
  STARRING: 'Starring', CREATORS: 'Created by', N_EPISODES: '{{n}} episodes', BORN: 'Born', DIED: 'Died', READ_MORE: 'Read more', READ_LESS: 'Show less',
  MOVIES: 'Movies', SERIES: 'Series', NO_TITLES: 'No other titles found.',
  KNOWN_FOR_ACTING: 'Actor', KNOWN_FOR_DIRECTING: 'Director', KNOWN_FOR_WRITING: 'Writer', KNOWN_FOR_PRODUCTION: 'Producer',
});
Object.assign(I18N.el, {
  STARRING: 'Πρωταγωνιστούν', CREATORS: 'Δημιουργία', N_EPISODES: '{{n}} επεισόδια', BORN: 'Γέννηση', DIED: 'Θάνατος', READ_MORE: 'Περισσότερα', READ_LESS: 'Λιγότερα',
  MOVIES: 'Ταινίες', SERIES: 'Σειρές', NO_TITLES: 'Δεν βρέθηκαν άλλοι τίτλοι.',
  KNOWN_FOR_ACTING: 'Ηθοποιός', KNOWN_FOR_DIRECTING: 'Σκηνοθέτης', KNOWN_FOR_WRITING: 'Σεναριογράφος', KNOWN_FOR_PRODUCTION: 'Παραγωγός',
});

// Stream rules (5.0)
Object.assign(I18N.en, {
  RULES_NAV: 'Stream rules', RULES_LEAVE_OUT: 'Leave out', RULES_RES_SIZE: 'Resolution and size', RULES_AUDIO: 'Audio',
  RULES_GROUPS: 'Release groups', RULES_KEYWORDS: 'Keywords', RULES_RANKING: 'Ranking and results', RULES_CONTENT: 'Catalogue content',
});
Object.assign(I18N.el, {
  RULES_NAV: 'Κανόνες ροών', RULES_LEAVE_OUT: 'Εξαίρεση', RULES_RES_SIZE: 'Ανάλυση και μέγεθος', RULES_AUDIO: 'Ήχος',
  RULES_GROUPS: 'Ομάδες κυκλοφορίας', RULES_KEYWORDS: 'Λέξεις-κλειδιά', RULES_RANKING: 'Κατάταξη και αποτελέσματα', RULES_CONTENT: 'Περιεχόμενο καταλόγων',
});

// Local files & libraries (5.2).
Object.assign(I18N.en, {
  NAV_LOCAL: 'Local', LOCAL_TITLE: 'Local files', LOCAL_ADD: 'Add library', LOCAL_SCAN_ALL: 'Scan all libraries', LOCAL_SCAN: 'Scan now',
  LOCAL_SCAN_STARTED: 'Scanning… new videos appear as they are matched.', LOCAL_N_VIDEOS: '{{n}} videos', LOCAL_N_EPISODES: '{{n}} episodes',
  LOCAL_EMPTY_TITLE: 'Your own videos, in AtlasMedia', LOCAL_EMPTY: 'Add a folder on this device, a USB drive, an SD card or a network share (PC or NAS). AtlasMedia finds your films and series, adds posters and keeps your progress.',
  LOCAL_MOVIES: 'Movies', LOCAL_SERIES: 'Series', LOCAL_OTHER: 'Other videos', LOCAL_OTHER_DESC: 'Videos that couldn’t be matched to a title. Play them, or fix the match.',
  LOCAL_SCANNING: 'Scanning your library…', LOCAL_SCANNING_DESC: 'Films and series appear here as they are found.', LOCAL_NOTHING_FOUND: 'No videos found',
  LOCAL_NOTHING_FOUND_DESC: 'Check that the folder holds video files and that the drive or computer is reachable, then scan again.',
  LOCAL_RESUME: 'Resume', LOCAL_TITLE_PAGE: 'Title page', LOCAL_TITLE_PAGE_DESC: 'Cast, details and online streams.', LOCAL_FIX_MATCH: 'Fix match',
  LOCAL_FIX_MATCH_DESC: 'Choose the right film or series for this file.', LOCAL_UNMATCH: 'Remove the match', LOCAL_MATCH_SAVED: 'Match saved', LOCAL_NO_RESULTS: 'Nothing found. Try another name.',
  LOCAL_BROWSE: 'Browse folders', LOCAL_BROWSE_DESC: 'Open any folder and play any video.', LOCAL_LAST_SCAN: 'Last scanned {{date}}', LOCAL_EDIT: 'Edit library',
  LOCAL_REMOVE: 'Remove library', LOCAL_REMOVE_DESC: 'Your files are not deleted.', LOCAL_REMOVE_CONFIRM: 'Select again to remove', LOCAL_FOLDER_EMPTY: 'This folder has no videos or folders.',
  LOCAL_NAME: 'Name', LOCAL_KIND: 'Contains', LOCAL_KIND_MIXED: 'Movies and series', LOCAL_KIND_MOVIES: 'Movies', LOCAL_KIND_SERIES: 'Series',
  LOCAL_SOURCE: 'Location', LOCAL_SOURCE_DEVICE: 'This device, USB drive or SD card', LOCAL_SOURCE_SMB: 'Network share (PC or NAS)',
  LOCAL_SMB_HOST: 'Computer', LOCAL_SMB_HOST_DESC: 'Name or address, e.g. 192.168.1.10 or NAS', LOCAL_SMB_SHARE: 'Shared folder', LOCAL_SMB_USER: 'User name',
  LOCAL_SMB_USER_DESC: 'Leave empty for guest access.', LOCAL_SMB_PASSWORD: 'Password', LOCAL_SMB_PASSWORD_SAVED: 'Saved on this device. Leave empty to keep it.', LOCAL_SAVED: 'Saved',
  LOCAL_SMB_DOMAIN: 'Domain or workgroup', OPTIONAL: 'Optional', LOCAL_FOLDER: 'Folder', LOCAL_CHOOSE_FOLDER: 'Choose a folder below.', LOCAL_SMB_PICK_SHARE: 'Choose a shared folder below.',
  LOCAL_SMB_ENTER_HOST: 'Enter the computer above, then connect.', LOCAL_SMB_CONNECT: 'Connect', LOCAL_UP: 'Up one folder', LOCAL_NO_FOLDERS: 'No folders here.',
  LOCAL_SAVE_SCAN: 'Save and scan', LOCAL_SAVED_SCANNING: 'Library saved. Scanning…', LOCAL_ONLY_IN_APP: 'Local files play in the AtlasMedia Player app.',
  LOCAL_NEED_FILES: 'Allow access to your files', LOCAL_NEED_FILES_DESC: 'Android’s All files access lets AtlasMedia read folders on this device and on USB drives.',
});
Object.assign(I18N.el, {
  NAV_LOCAL: 'Τοπικά', LOCAL_TITLE: 'Τοπικά αρχεία', LOCAL_ADD: 'Προσθήκη βιβλιοθήκης', LOCAL_SCAN_ALL: 'Σάρωση όλων των βιβλιοθηκών', LOCAL_SCAN: 'Σάρωση τώρα',
  LOCAL_SCAN_STARTED: 'Σάρωση… τα νέα βίντεο εμφανίζονται μόλις αναγνωριστούν.', LOCAL_N_VIDEOS: '{{n}} βίντεο', LOCAL_N_EPISODES: '{{n}} επεισόδια',
  LOCAL_EMPTY_TITLE: 'Τα δικά σας βίντεο, στο AtlasMedia', LOCAL_EMPTY: 'Προσθέστε έναν φάκελο της συσκευής, ενός USB, μιας κάρτας SD ή ενός κοινόχρηστου φακέλου δικτύου (PC ή NAS). Το AtlasMedia βρίσκει ταινίες και σειρές, προσθέτει αφίσες και κρατά την πρόοδό σας.',
  LOCAL_MOVIES: 'Ταινίες', LOCAL_SERIES: 'Σειρές', LOCAL_OTHER: 'Άλλα βίντεο', LOCAL_OTHER_DESC: 'Βίντεο που δεν αντιστοιχίστηκαν σε τίτλο. Παίξτε τα ή διορθώστε την αντιστοίχιση.',
  LOCAL_SCANNING: 'Σάρωση της βιβλιοθήκης…', LOCAL_SCANNING_DESC: 'Οι ταινίες και οι σειρές εμφανίζονται εδώ μόλις βρεθούν.', LOCAL_NOTHING_FOUND: 'Δεν βρέθηκαν βίντεο',
  LOCAL_NOTHING_FOUND_DESC: 'Ελέγξτε ότι ο φάκελος έχει αρχεία βίντεο και ότι ο δίσκος ή ο υπολογιστής είναι διαθέσιμος, και σαρώστε ξανά.',
  LOCAL_RESUME: 'Συνέχεια', LOCAL_TITLE_PAGE: 'Σελίδα τίτλου', LOCAL_TITLE_PAGE_DESC: 'Ηθοποιοί, λεπτομέρειες και online ροές.', LOCAL_FIX_MATCH: 'Διόρθωση αντιστοίχισης',
  LOCAL_FIX_MATCH_DESC: 'Επιλέξτε τη σωστή ταινία ή σειρά για αυτό το αρχείο.', LOCAL_UNMATCH: 'Αφαίρεση αντιστοίχισης', LOCAL_MATCH_SAVED: 'Η αντιστοίχιση αποθηκεύτηκε', LOCAL_NO_RESULTS: 'Δεν βρέθηκε τίποτα. Δοκιμάστε άλλο όνομα.',
  LOCAL_BROWSE: 'Περιήγηση φακέλων', LOCAL_BROWSE_DESC: 'Ανοίξτε οποιονδήποτε φάκελο και παίξτε οποιοδήποτε βίντεο.', LOCAL_LAST_SCAN: 'Τελευταία σάρωση {{date}}', LOCAL_EDIT: 'Επεξεργασία βιβλιοθήκης',
  LOCAL_REMOVE: 'Αφαίρεση βιβλιοθήκης', LOCAL_REMOVE_DESC: 'Τα αρχεία σας δεν διαγράφονται.', LOCAL_REMOVE_CONFIRM: 'Επιλέξτε ξανά για αφαίρεση', LOCAL_FOLDER_EMPTY: 'Ο φάκελος δεν έχει βίντεο ή φακέλους.',
  LOCAL_NAME: 'Όνομα', LOCAL_KIND: 'Περιέχει', LOCAL_KIND_MIXED: 'Ταινίες και σειρές', LOCAL_KIND_MOVIES: 'Ταινίες', LOCAL_KIND_SERIES: 'Σειρές',
  LOCAL_SOURCE: 'Τοποθεσία', LOCAL_SOURCE_DEVICE: 'Αυτή η συσκευή, USB ή κάρτα SD', LOCAL_SOURCE_SMB: 'Κοινόχρηστος φάκελος δικτύου (PC ή NAS)',
  LOCAL_SMB_HOST: 'Υπολογιστής', LOCAL_SMB_HOST_DESC: 'Όνομα ή διεύθυνση, π.χ. 192.168.1.10 ή NAS', LOCAL_SMB_SHARE: 'Κοινόχρηστος φάκελος', LOCAL_SMB_USER: 'Όνομα χρήστη',
  LOCAL_SMB_USER_DESC: 'Αφήστε κενό για πρόσβαση επισκέπτη.', LOCAL_SMB_PASSWORD: 'Κωδικός', LOCAL_SMB_PASSWORD_SAVED: 'Αποθηκευμένος σε αυτή τη συσκευή. Αφήστε κενό για να μείνει.', LOCAL_SAVED: 'Αποθηκεύτηκε',
  LOCAL_SMB_DOMAIN: 'Τομέας ή ομάδα εργασίας', OPTIONAL: 'Προαιρετικό', LOCAL_FOLDER: 'Φάκελος', LOCAL_CHOOSE_FOLDER: 'Επιλέξτε φάκελο παρακάτω.', LOCAL_SMB_PICK_SHARE: 'Επιλέξτε κοινόχρηστο φάκελο παρακάτω.',
  LOCAL_SMB_ENTER_HOST: 'Συμπληρώστε τον υπολογιστή και πατήστε Σύνδεση.', LOCAL_SMB_CONNECT: 'Σύνδεση', LOCAL_UP: 'Έναν φάκελο πάνω', LOCAL_NO_FOLDERS: 'Δεν υπάρχουν φάκελοι εδώ.',
  LOCAL_SAVE_SCAN: 'Αποθήκευση και σάρωση', LOCAL_SAVED_SCANNING: 'Η βιβλιοθήκη αποθηκεύτηκε. Σάρωση…', LOCAL_ONLY_IN_APP: 'Τα τοπικά αρχεία παίζουν μέσα στην εφαρμογή AtlasMedia Player.',
  LOCAL_NEED_FILES: 'Επιτρέψτε πρόσβαση στα αρχεία σας', LOCAL_NEED_FILES_DESC: 'Η Πρόσβαση σε όλα τα αρχεία του Android επιτρέπει στο AtlasMedia να διαβάζει φακέλους της συσκευής και USB.',
});
applyInterface(null); // label the new Local menu entry now that its text exists
