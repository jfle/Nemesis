/* Search 2.0: one field and combinable filters on top of personal suggestions. It uses the paired AtlasMedia Server and
   runs next to Discover and Search, which do not depend on it. Loaded before app.js, which registers the route. */
Object.assign(I18N.en, {
  NAV_EXPLORE: 'Search 2.0', X_TITLE: 'Search 2.0', X_FIELD: 'Title, actor, genre, or what you feel like watching', X_ASK: 'Find “{{q}}”', X_ASK_AI: 'Understands phrases such as “something dark, but not horror”',
  X_ASK_PLAIN: 'Uses the filters found in the phrase', X_BY_TITLE: 'Titles named “{{q}}”', X_PERSON: 'Person', X_ALL: 'All', X_MOVIES: 'Movies', X_SERIES: 'Series', X_CATEGORY: 'Category', X_GENRE: 'Genre', X_WITHOUT: 'Without',
  X_PROVIDER: 'Service', X_YEAR: 'Year', X_RATING: 'Rating', X_SORT: 'Sort', X_UNSEEN: 'Not watched', X_ANY: 'Any', X_CLEAR: 'Clear', X_MATCH: 'For you', X_POPULAR: 'Popular', X_TOP: 'Top rated', X_NEWEST: 'Newest',
  X_PICK: 'Picked for you', X_ROW_SERIES: 'Series for you', X_ROW_MOVIES: 'Movies for you', X_ROW_BECAUSE: 'Because you watched {{x}}', X_ROW_PERSON: 'More with {{x}}', X_ROW_POPULAR: 'Popular now',
  X_WHY_BECAUSE: 'Because you watched {{x}}', X_WHY_PEOPLE: 'With {{x}}', X_WHY_GENRES: 'You often watch: {{x}}', X_LOADING: 'Finding titles you have not watched…', X_SEARCHING: 'Searching…', X_MORE: 'Show more', X_NONE: 'No titles match these filters',
  X_NONE_HINT: 'Remove a filter to see more.', X_SAVE: 'Save as row', X_SAVE_NAME: 'Name of the row', X_SAVED: 'The row was added to Search 2.0.', X_ROWS: 'My rows', X_ROWS_EMPTY: 'Choose filters, then “Save as row” to keep them on this page.',
  X_UP: 'Move up', X_HIDE: 'Hide', X_SHOW: 'Show', X_DELETE: 'Delete', X_OPINION: 'What do you think of {{x}}?', X_LIKE: 'I like it', X_LIKE_DESC: 'More like this', X_DISLIKE: 'Not interested', X_DISLIKE_DESC: 'Will not be suggested again',
  X_SEEN: 'Already watched', X_SEEN_DESC: 'Leaves your watch history as it is', X_UNDO: 'Clear my answer', X_NOTED: 'Suggestions updated.', X_OPEN: 'Open', X_RATE: 'Rate suggestion: {{x}}', X_RESULTS: 'Results',
  X_NEW: 'No history in this profile yet, so these are popular titles.', X_FROM: 'From {{x}}', X_BEFORE: 'Before {{x}}', X_WITHOUT_X: 'Without {{x}}', X_MIC: 'Voice search',
  X_AI: 'Let the AI choose', X_AI_TEXT: 'It picks from titles you have not watched, based on what you watch and like.', X_AI_FOR: 'AI picks: {{x}}', X_AI_WAIT: 'The AI is choosing for you…', X_AI_OFF: 'The AI did not answer. These come from your history.',
  X_TASTE: '{{x}}, this is what you like', X_TASTE_ME: 'This is what you like', X_TASTE_TEXT: 'From what you have watched. Choose a style, then an actor, to see well-rated titles you have not watched.', X_TASTE_ACTORS: 'Your favourite actors: {{x}}', X_TASTE_NONE: 'No actor appears in two or more of your titles here yet.', X_TASTE_COUNT: 'In {{n}} you watched', X_TASTE_ANY: 'Any of these actors', X_TASTE_STYLE: 'All titles: {{x}}', X_ANY_OF: 'any of them',
  X_AI_ME: 'Choose for me', X_AI_LIGHT: 'Something light and funny', X_AI_TENSE: 'Something tense with twists', X_AI_TONIGHT: 'A movie for tonight', X_AI_BINGE: 'A series to get hooked on', X_AI_NEW: 'Surprise me with something different',
  X_MOOD: 'What are you in the mood for?', X_FILTERS: 'Filters', X_PEOPLE: 'Your people', X_ACTORS: 'Actors', X_DIRECTORS: 'Directors', X_ACTOR: 'Actor', X_DIRECTOR: 'Director', X_PEOPLE_TEXT: 'Choose someone to see what you have not watched, or to keep them as a favourite.',
  X_PEOPLE_NONE: 'Nobody here yet. Search for a name and add it to your favourites.', X_KEPT: 'Favourite', X_KEEP: 'Add to favourites', X_UNKEEP: 'Remove from favourites', X_KEEP_DESC: 'Counts more in your suggestions', X_KEPT_NOTE: '{{x}} is now a favourite.', X_UNKEPT_NOTE: '{{x}} is no longer a favourite.',
  X_UNSEEN_BY: 'Show what I have not watched', X_FILMOGRAPHY: 'Full filmography', X_GENRES_YOU: 'What you usually watch', X_ROW_DIRECTOR: 'From director {{x}}', X_WHY_DIRECTORS: 'Directed by {{x}}', X_DIRECTED_BY: 'Director: {{x}}', X_SPOTS: 'Top suggestions',
});
Object.assign(I18N.el, {
  NAV_EXPLORE: 'Αναζήτηση 2.0', X_TITLE: 'Αναζήτηση 2.0', X_FIELD: 'Τίτλος, ηθοποιός, είδος ή τι έχετε όρεξη να δείτε', X_ASK: 'Εύρεση: «{{q}}»', X_ASK_AI: 'Καταλαβαίνει φράσεις όπως «κάτι σκοτεινό, αλλά όχι τρόμου»',
  X_ASK_PLAIN: 'Χρησιμοποιεί τα φίλτρα που αναφέρει η φράση', X_BY_TITLE: 'Τίτλοι με όνομα «{{q}}»', X_PERSON: 'Πρόσωπο', X_ALL: 'Όλα', X_MOVIES: 'Ταινίες', X_SERIES: 'Σειρές', X_CATEGORY: 'Κατηγορία', X_GENRE: 'Είδος', X_WITHOUT: 'Χωρίς',
  X_PROVIDER: 'Πάροχος', X_YEAR: 'Έτος', X_RATING: 'Βαθμολογία', X_SORT: 'Ταξινόμηση', X_UNSEEN: 'Δεν τα έχω δει', X_ANY: 'Όλα', X_CLEAR: 'Καθαρισμός', X_MATCH: 'Για εσάς', X_POPULAR: 'Δημοφιλή', X_TOP: 'Καλύτερη βαθμολογία', X_NEWEST: 'Νεότερα',
  X_PICK: 'Επιλογή για εσάς', X_ROW_SERIES: 'Σειρές για εσάς', X_ROW_MOVIES: 'Ταινίες για εσάς', X_ROW_BECAUSE: 'Επειδή είδατε: {{x}}', X_ROW_PERSON: 'Περισσότερα με: {{x}}', X_ROW_POPULAR: 'Δημοφιλή τώρα',
  X_WHY_BECAUSE: 'Επειδή είδατε: {{x}}', X_WHY_PEOPLE: 'Με: {{x}}', X_WHY_GENRES: 'Βλέπετε συχνά: {{x}}', X_LOADING: 'Αναζήτηση τίτλων που δεν έχετε δει…', X_SEARCHING: 'Αναζήτηση…', X_MORE: 'Περισσότερα', X_NONE: 'Κανένας τίτλος δεν ταιριάζει στα φίλτρα',
  X_NONE_HINT: 'Αφαιρέστε ένα φίλτρο για περισσότερα αποτελέσματα.', X_SAVE: 'Αποθήκευση ως σειρά τίτλων', X_SAVE_NAME: 'Όνομα', X_SAVED: 'Προστέθηκε στην Αναζήτηση 2.0.', X_ROWS: 'Οι λίστες μου', X_ROWS_EMPTY: 'Επιλέξτε φίλτρα και μετά «Αποθήκευση ως σειρά τίτλων» για να μείνουν σε αυτή τη σελίδα.',
  X_UP: 'Μετακίνηση πάνω', X_HIDE: 'Απόκρυψη', X_SHOW: 'Εμφάνιση', X_DELETE: 'Διαγραφή', X_OPINION: 'Τι γνώμη έχετε για: {{x}};', X_LIKE: 'Μου αρέσει', X_LIKE_DESC: 'Περισσότερα παρόμοια', X_DISLIKE: 'Δεν με ενδιαφέρει', X_DISLIKE_DESC: 'Δεν θα προταθεί ξανά',
  X_SEEN: 'Το έχω δει', X_SEEN_DESC: 'Δεν αλλάζει το ιστορικό προβολών', X_UNDO: 'Αναίρεση απάντησης', X_NOTED: 'Οι προτάσεις ενημερώθηκαν.', X_OPEN: 'Άνοιγμα', X_RATE: 'Γνώμη για την πρόταση: {{x}}', X_RESULTS: 'Αποτελέσματα',
  X_NEW: 'Το προφίλ δεν έχει ακόμη ιστορικό, γι’ αυτό βλέπετε δημοφιλείς τίτλους.', X_FROM: 'Από {{x}}', X_BEFORE: 'Πριν το {{x}}', X_WITHOUT_X: 'Χωρίς: {{x}}', X_MIC: 'Φωνητική αναζήτηση',
  X_AI: 'Να διαλέξει το AI', X_AI_TEXT: 'Επιλέγει τίτλους που δεν έχεις δει, με βάση όσα βλέπεις και σου αρέσουν.', X_AI_FOR: 'Επιλογές του AI: {{x}}', X_AI_WAIT: 'Το AI διαλέγει για σένα…', X_AI_OFF: 'Το AI δεν απάντησε. Οι προτάσεις βασίζονται στο ιστορικό σου.',
  X_TASTE: '{{x}}, αυτά σου αρέσουν', X_TASTE_ME: 'Αυτά σου αρέσουν', X_TASTE_TEXT: 'Με βάση όσα έχεις δει. Διάλεξε είδος και μετά ηθοποιό, για να βρεις τίτλους με υψηλή βαθμολογία που δεν έχεις δει.', X_TASTE_ACTORS: 'Οι αγαπημένοι σου ηθοποιοί: {{x}}', X_TASTE_NONE: 'Κανένας ηθοποιός δεν εμφανίζεται ακόμη σε δύο ή περισσότερους τίτλους σου εδώ.', X_TASTE_COUNT: 'Σε {{n}} που έχεις δει', X_TASTE_ANY: 'Οποιοσδήποτε από αυτούς', X_TASTE_STYLE: 'Όλοι οι τίτλοι: {{x}}', X_ANY_OF: 'οποιοσδήποτε',
  X_AI_ME: 'Διάλεξε για μένα', X_AI_LIGHT: 'Κάτι ελαφρύ και αστείο', X_AI_TENSE: 'Κάτι με ένταση και ανατροπές', X_AI_TONIGHT: 'Μια ταινία για απόψε', X_AI_BINGE: 'Μια σειρά για να κολλήσω', X_AI_NEW: 'Κάτι διαφορετικό από όσα βλέπω',
  X_MOOD: 'Τι έχεις όρεξη να δεις;', X_FILTERS: 'Φίλτρα', X_PEOPLE: 'Τα πρόσωπά σου', X_ACTORS: 'Ηθοποιοί', X_DIRECTORS: 'Σκηνοθέτες', X_ACTOR: 'Ηθοποιός', X_DIRECTOR: 'Σκηνοθέτης', X_PEOPLE_TEXT: 'Διάλεξε κάποιον για να δεις τι δεν έχεις δει ή για να τον κρατήσεις στα αγαπημένα.',
  X_PEOPLE_NONE: 'Δεν υπάρχει κανείς ακόμη. Αναζήτησε ένα όνομα και πρόσθεσέ το στα αγαπημένα.', X_KEPT: 'Αγαπημένο', X_KEEP: 'Προσθήκη στα αγαπημένα', X_UNKEEP: 'Αφαίρεση από τα αγαπημένα', X_KEEP_DESC: 'Μετράει περισσότερο στις προτάσεις σου', X_KEPT_NOTE: 'Στα αγαπημένα: {{x}}', X_UNKEPT_NOTE: 'Εκτός αγαπημένων: {{x}}',
  X_UNSEEN_BY: 'Τι δεν έχω δει', X_FILMOGRAPHY: 'Όλη η φιλμογραφία', X_GENRES_YOU: 'Τι βλέπεις συνήθως', X_ROW_DIRECTOR: 'Σκηνοθεσία: {{x}}', X_WHY_DIRECTORS: 'Σκηνοθεσία: {{x}}', X_DIRECTED_BY: 'Σκηνοθεσία: {{x}}', X_SPOTS: 'Κορυφαίες προτάσεις',
});
const X_GENRES = {
  action: ['Action', 'Δράση'], adventure: ['Adventure', 'Περιπέτεια'], animation: ['Animation', 'Κινούμενα σχέδια'], comedy: ['Comedy', 'Κωμωδία'], crime: ['Crime', 'Έγκλημα'], documentary: ['Documentary', 'Ντοκιμαντέρ'],
  drama: ['Drama', 'Δράμα'], family: ['Family', 'Οικογενειακό'], fantasy: ['Fantasy', 'Φαντασία'], history: ['History', 'Ιστορικό'], horror: ['Horror', 'Τρόμος'], mystery: ['Mystery', 'Μυστήριο'], reality: ['Reality', 'Ριάλιτι'],
  romance: ['Romance', 'Ρομαντικό'], scifi: ['Sci-fi', 'Επιστημονική φαντασία'], thriller: ['Thriller', 'Θρίλερ'], war: ['War', 'Πολεμικό'], western: ['Western', 'Γουέστερν'],
};
const xGenre = (id) => X_GENRES[id]?.[UI_LANG === 'el' ? 1 : 0] || id;

/** Runs the Search 2.0 page. State lives here, so returning from a title shows the same results. */
const explore = (() => {
  const blank = () => ({ type: 'all', text: '', people: [], directors: [], anyPerson: false, genres: [], without: [], providers: [], theme: '', words: [], include: [], exclude: [], from: null, to: null, minRating: 0, unseen: true, sort: 'match' });
  let f = blank(), options = null, custom = [], category = ''; // category: name shown for a category made on this player
  let home = null, homeAt = 0, homeType = '', results = null, next = null, request = 0, typed = '', account = '', asked = '', role = 'actor', open = false; // role: shown tab of the people row. open: the filter chips are unfolded. asked: phrase the shown results answer
  const SPARK = '<svg viewBox="0 0 24 24"><path d="M12 3l2 6 6 2-6 2-2 6-2-6-6-2 6-2z"/></svg>';

  const box = () => $('#x-body');
  const filtered = () => Boolean(f.text || f.people.length || f.directors.length || f.genres.length || f.without.length || f.providers.length || f.theme || f.words.length || f.include.length || f.from || f.to || f.minRating || f.sort !== 'match' || !f.unseen);
  const themeName = (x) => (UI_LANG === 'el' ? x.el : x.label);
  const categoryName = () => category || (f.theme && themeName(options.themes.find((x) => x.id === f.theme) || { el: f.theme, label: f.theme })) || '';
  const years = () => { const now = new Date().getFullYear(), out = [['', t('X_ANY')], [`${now}-${now}`, String(now)], [`${now - 1}-${now - 1}`, String(now - 1)]];
    for (let d = Math.floor(now / 10) * 10; d >= 1980; d -= 10) out.push([`${d}-${d + 9}`, `${d}–${d + 9}`]);
    return [...out, ['-1979', t('X_BEFORE', { x: 1980 })]]; };
  const yearValue = () => (f.from || f.to ? `${f.from || ''}-${f.to || ''}` : '');
  const yearName = () => (years().find(([v]) => v === yearValue()) || ['', f.from && f.to ? `${f.from}–${f.to}` : f.from ? t('X_FROM', { x: f.from }) : t('X_BEFORE', { x: f.to + 1 })])[1];
  const sorts = () => [['match', t('X_MATCH')], ['popular', t('X_POPULAR')], ['rating', t('X_TOP')], ['newest', t('X_NEWEST')]];

  function why(c) {
    const w = c.why || {};
    if (w.note) return w.note;
    if (w.because?.length) return t('X_WHY_BECAUSE', { x: w.because.join(', ') });
    if (w.directors?.length) return t('X_WHY_DIRECTORS', { x: w.directors.join(', ') });
    if (w.people?.length) return t('X_WHY_PEOPLE', { x: w.people.join(', ') });
    return w.genres?.length ? t('X_WHY_GENRES', { x: w.genres.map(xGenre).join(', ') }) : '';
  }
  const model = (c) => ({ id: c.imdbId, type: c.mediaType, name: c.title, year: c.year || '', poster: c.poster || '', background: c.background || '', description: c.overview || '', rating: c.voteAverage ? c.voteAverage.toFixed(1) : '' });
  const cards = new Map();
  function tileOf(c) {
    const id = `${c.mediaType}:${c.tmdbId}`, reason = why(c);
    cards.set(id, c);
    return `<div class="tile x-tile" data-x="${id}">${posterCard(model(c))}<div class="tile-cap"><div class="lc-t">${esc(c.title)}</div>
      <div class="lc-s">${esc([c.year, typeName(c.mediaType), c.providers?.[0]].filter(Boolean).join(' · '))}</div></div>
      <button class="x-why${c.feedback === 'like' ? ' on' : ''}" data-rate="${id}" title="${esc(reason)}" aria-label="${esc([t('X_RATE', { x: c.title }), reason].filter(Boolean).join('. '))}">${SPARK}<span>${esc(reason || t('X_LIKE'))}</span></button></div>`;
  }
  const row = (title, list, extra = '') => `<section class="rowline x-row"${extra}><h2>${esc(title)}</h2><div class="scroller">${list.map(tileOf).join('')}</div></section>`;
  const rowTitle = (r) => t(`X_ROW_${r.kind.toUpperCase()}`, { x: r.subject });

  function drawFilters(focus = '') {
    const el = $('#x-filters');
    if (!el || !options) return;
    const chip = (key, name, value) => `<button class="chip${value ? ' on' : ''}" data-filter="${key}" aria-haspopup="dialog">${esc(name)}${value ? `<b>${esc(value)}</b>` : ''}</button>`;
    const names = (list) => list.map(xGenre).join(', ');
    const set = [categoryName(), f.genres.length, f.without.length, f.providers.length, yearValue(), f.minRating, f.sort !== 'match', !f.unseen].filter(Boolean).length;
    const drop = (attrs, name) => `<button class="chip on" ${attrs}>${esc(name)} ${ICON.x}</button>`;
    el.innerHTML = `<div class="x-bar"><div class="catalog-media" role="group">${[['all', 'X_ALL'], ['movie', 'X_MOVIES'], ['series', 'X_SERIES']].map(([v, k]) => `<button data-type="${v}" aria-pressed="${f.type === v}">${t(k)}</button>`).join('')}</div>
      <button class="chip${set ? ' on' : ''}" data-filters aria-expanded="${open}" aria-controls="x-chips">${t('X_FILTERS')}${set ? `<b>${set}</b>` : ''}</button>
      ${f.text ? drop('data-drop="text"', f.text) : ''}${f.directors.map((p) => drop(`data-drop="d${p.id}"`, t('X_DIRECTED_BY', { x: p.name }))).join('')}${f.people.map((p) => drop(`data-drop="${p.id}"`, p.name)).join('')}${f.anyPerson && f.people.length > 1 ? `<span class="muted">${t('X_ANY_OF')}</span>` : ''}
      ${filtered() ? `<button class="chip" data-save>${t('X_SAVE')}</button>` : ''}${filtered() || asked ? `<button class="chip" data-clear>${t('X_CLEAR')}</button>` : ''}</div>
      <div class="chips" id="x-chips"${open ? '' : ' hidden'}>${chip('theme', t('X_CATEGORY'), categoryName())}${chip('genres', t('X_GENRE'), names(f.genres))}${chip('without', t('X_WITHOUT'), names(f.without))}${options.providers.length ? chip('providers', t('X_PROVIDER'), f.providers.map((p) => options.providers.find((x) => x.id === p)?.label || p).join(', ')) : ''}
      ${chip('years', t('X_YEAR'), yearValue() && yearName())}${chip('minRating', t('X_RATING'), f.minRating ? `${f.minRating}+` : '')}${chip('sort', t('X_SORT'), f.sort !== 'match' ? sorts().find(([v]) => v === f.sort)[1] : '')}
      <button class="chip${f.unseen ? ' on' : ''}" data-unseen aria-pressed="${f.unseen}">${t('X_UNSEEN')}</button></div>`;
    if (focus) navigation.focus($(focus, el) || $('button', el));
  }

  // ---------------------------------------------------------------- people and styles
  const styleName = (s) => (s.kind === 'genre' ? xGenre(s.id) : themeName(options.themes.find((x) => x.id === s.id) || { el: s.id, label: s.id }));
  const faces = new Map();
  const isKept = (id) => (options?.people || []).some((p) => p.id === id);
  const face = (p, who) => { faces.set(`${who}:${p.id}`, { ...p, role: who }); return `<button class="x-actor${p.kept ? ' on' : ''}" data-person="${who}:${p.id}"${p.titles.length ? ` title="${esc(p.titles.join(', '))}"` : ''}><span class="x-portrait"><span class="avatar">${initials(p.name)}</span>${p.photo ? `<img src="${esc(p.photo.replace('/w185/', '/h632/'))}" alt="" loading="lazy" onerror="this.remove()">` : ''}</span><b>${esc(p.name)}</b><small>${p.kept ? t('X_KEPT') : t('X_TASTE_COUNT', { n: p.titles.length })}</small></button>`; };
  function peopleHtml() {
    const lists = { actor: home.taste?.actors, director: home.taste?.directors };
    if (!lists.actor || !lists.director) return ''; // a server before 1.28.0
    const list = lists[role];
    return `<div class="x-head"><h2>${t('X_PEOPLE')}</h2><div class="catalog-media" role="group">${[['actor', 'X_ACTORS'], ['director', 'X_DIRECTORS']].map(([v, k]) => `<button data-role="${v}" aria-pressed="${role === v}">${t(k)}</button>`).join('')}</div></div>
      <p class="muted">${t(list.length ? 'X_PEOPLE_TEXT' : 'X_PEOPLE_NONE')}</p>${list.length ? `<div class="scroller x-actors">${list.map((p) => face(p, role)).join('')}</div>` : ''}`;
  }
  const stylesHtml = () => { const list = home.taste?.styles || []; return list.length ? `<section class="x-styles"><h2>${t('X_GENRES_YOU')}</h2><div class="chips">${list.map((x) => `<button class="chip" data-style="${esc(`${x.kind}:${x.id}`)}">${esc(styleName(x))}</button>`).join('')}</div></section>` : ''; };
  const firstResult = () => navigation.focus($('.x-tile a', box()) || $('[data-clear]') || $('#x-q'));
  /** Runs filters chosen from the page itself and lands on the first title, unless the viewer moved on meanwhile. */
  async function show(filters) {
    f = { ...blank(), type: f.type, ...filters }; category = ''; results = null; drawFilters();
    const mine = request + 1;
    await run();
    if (mine === request && box()) firstResult();
  }
  const showPerson = (p) => show({ [p.role === 'director' ? 'directors' : 'people']: [{ id: p.id, name: p.name }] });
  async function keep(p, on) {
    const owner = account;
    await api('/api/explore/people', { id: p.id, name: p.name, photo: p.photo || null, role: p.role, on });
    if (owner !== account) return;
    if (options) options.people = [...(on ? [{ id: p.id, name: p.name, role: p.role, photo: p.photo }] : []), ...(options.people || []).filter((x) => x.id !== p.id)];
    toast(t(on ? 'X_KEPT_NOTE' : 'X_UNKEPT_NOTE', { x: p.name }));
    void refresh();
  }
  function person(key) {
    const p = faces.get(key);
    if (!p) return;
    const on = isKept(p.id);
    sheet(`<h3>${esc(p.name)}</h3><p class="sheet-copy">${esc([t(p.role === 'director' ? 'X_DIRECTOR' : 'X_ACTOR'), ...(p.titles || []).slice(0, 3)].join(' · '))}</p>
      <button class="opt" data-do="show">${ICON.search}<span>${t('X_UNSEEN_BY')}</span></button><button class="opt" data-do="films">${ICON.ok}<span>${t('X_FILMOGRAPHY')}</span></button>
      <button class="opt" data-do="keep" aria-pressed="${on}">${on ? ICON.x : ICON.plus}<span>${t(on ? 'X_UNKEEP' : 'X_KEEP')}<span class="sub">${t('X_KEEP_DESC')}</span></span></button>`);
    actionSheet.querySelectorAll('[data-do]').forEach((b) => { b.onclick = async () => {
      closeSheet();
      if (b.dataset.do === 'films') location.hash = `#/person/${p.id}`;
      else if (b.dataset.do === 'show') await showPerson(p);
      else try { await keep(p, !on); } catch (e) { toast(e.message); }
    }; });
    navigation.focus(actionSheet.querySelector('.opt'));
  }
  /** The favourite button on a person's own page. It stays out of the way without a paired, recent server. */
  async function personButton(slot, p) {
    let on;
    try { const fresh = await api('/api/explore/options'); if (!Array.isArray(fresh.people)) return; on = fresh.people.some((x) => x.id === p.id); if (options) options.people = fresh.people; } catch { return; }
    if (!slot?.isConnected) return;
    const draw = () => { slot.innerHTML = `<button class="btn ${on ? 'grey' : 'blue'}" aria-pressed="${on}">${on ? ICON.ok : ICON.plus}${t(on ? 'X_UNKEEP' : 'X_KEEP')}</button>`; slot.firstChild.onclick = async (e) => {
      e.currentTarget.disabled = true;
      try { await keep(p, !on); on = !on; } catch (x) { toast(x.message); }
      if (slot.isConnected) { const had = slot.contains(document.activeElement) || document.activeElement === document.body; draw(); if (had) navigation.focus(slot.firstChild); }
    }; };
    draw();
  }

  // ---------------------------------------------------------------- spotlight and moods
  let spot = '', spotAt = 0; // spot: title the viewer chose in the spotlight strip. spotAt: when it last changed
  const keyOf = (c) => `${c.mediaType}:${c.tmdbId}`;
  const sized = (url, size) => url.replace('/w1280/', `/${size}/`);
  const backdrop = (url) => `<img src="${esc(url)}" alt="" onerror="this.remove()">`;
  /** The suggestions with artwork, best first. The server's own choice always leads. */
  function spots() {
    const seen = new Set(), all = [...(home.picks || []), ...home.rows.flatMap((r) => r.items)].filter((c) => c.background && c.imdbId);
    return [home.hero, ...all].filter((c) => c && !seen.has(keyOf(c)) && seen.add(keyOf(c))).slice(0, 6);
  }
  const heroCopy = (h) => `<span class="feature-meta">${esc([t(home.history === 'none' ? 'X_ROW_POPULAR' : 'X_PICK'), h.year, typeName(h.mediaType), h.voteAverage && `★ ${h.voteAverage.toFixed(1)}`, h.providers?.join(', ')].filter(Boolean).join(' · '))}</span><h2>${esc(h.title)}</h2><p>${esc(h.overview || '')}</p><p class="x-reason">${esc(why(h))}</p>
      <div class="x-actions"><a class="btn white" href="#/title/${h.mediaType}/${esc(h.imdbId)}" data-card="${registerCard(`x-hero:${h.imdbId}`, model(h))}">${t('X_OPEN')}${ICON.chev}</a><button class="btn grey" data-rate="${keyOf(h)}">${SPARK}${t('X_LIKE')} / ${t('X_DISLIKE')}</button></div>`;
  function heroHtml(list) {
    const h = list.find((c) => keyOf(c) === spot) || list[0];
    if (!h) return '';
    list.forEach((c) => cards.set(keyOf(c), c));
    const strip = list.length > 1 ? `<div class="scroller x-spots" role="group" aria-label="${t('X_SPOTS')}">${list.map((c) => `<button class="x-spot" data-spot="${keyOf(c)}" aria-current="${c === h}" aria-label="${esc(c.title)}">${c.background ? `<img src="${esc(sized(c.background, 'w300'))}" alt="" onerror="this.remove()">` : ''}<span>${esc(c.title)}</span></button>`).join('')}</div>` : '';
    return `<article class="home-feature x-hero" data-x="${keyOf(h)}">${h.background ? backdrop(h.background) : ''}<div class="x-stage"><div class="feature-copy">${heroCopy(h)}</div>${strip}</div></article>`;
  }
  /** Moving along the strip changes the artwork and text above it. The strip itself stays, so focus is never lost. */
  function showSpot(id) {
    const el = $('.x-hero', box()), c = cards.get(id);
    if (!el || !c || el.dataset.x === id) return;
    spot = el.dataset.x = id; spotAt = performance.now();
    $('.feature-copy', el).innerHTML = heroCopy(c);
    el.querySelectorAll('[data-spot]').forEach((b) => b.setAttribute('aria-current', String(b.dataset.spot === id)));
    setAmbient(c.background || null);
    const old = el.querySelectorAll(':scope > img');
    if (!c.background) { old.forEach((i) => i.remove()); return; }
    const img = new Image();
    img.alt = ''; img.className = 'x-in';
    img.onload = () => { if (!el.isConnected || el.dataset.x !== id) return; el.querySelectorAll(':scope > img').forEach((i) => setTimeout(() => i.remove(), 450)); el.prepend(img); el.querySelectorAll(':scope > img').forEach((i) => { i.style.zIndex = i === img ? -2 : -3; }); };
    img.onerror = () => { if (el.dataset.x === id) el.querySelectorAll(':scope > img').forEach((i) => i.remove()); };
    img.src = c.background;
  }
  const MOOD_ICONS = {
    ME: SPARK,
    LIGHT: '<svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="9"/><path d="M8 14c1 2 2.4 3 4 3s3-1 4-3M9 9h.01M15 9h.01"/></svg>',
    TENSE: '<svg viewBox="0 0 24 24"><path d="M13 2L5 14h6l-1 8 8-12h-6z"/></svg>',
    TONIGHT: '<svg viewBox="0 0 24 24"><path d="M20 14.5A8.5 8.5 0 1 1 9.5 4a7 7 0 0 0 10.5 10.5z"/></svg>',
    BINGE: '<svg viewBox="0 0 24 24"><rect x="3" y="8" width="18" height="12" rx="2"/><path d="M6 5h12M8 2h8M10.5 11.5v5l4-2.5z"/></svg>',
    NEW: '<svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="9"/><path d="M15.5 8.5l-2 5-5 2 2-5z"/></svg>',
  };
  const MOOD_ART = {
    LIGHT: (c) => c.genres?.some((g) => ['comedy', 'family', 'animation'].includes(g)),
    TENSE: (c) => c.genres?.some((g) => ['thriller', 'mystery', 'crime', 'horror'].includes(g)),
    TONIGHT: (c) => c.mediaType === 'movie', BINGE: (c) => c.mediaType === 'series', NEW: () => true, ME: () => true,
  };
  /** Each mood shows artwork from a suggestion that fits it. Without one, the card keeps its colour and icon. */
  function moodsHtml(taken) {
    const moods = ['ME', 'LIGHT', 'TENSE', 'TONIGHT', 'BINGE', 'NEW'].filter((m) => !(m === 'TONIGHT' && f.type === 'series') && !(m === 'BINGE' && f.type === 'movie'));
    const pool = [...home.rows.flatMap((r) => r.items), ...(home.picks || [])].filter((c) => c.background), used = new Set(taken.map(keyOf)), art = {};
    for (const m of ['LIGHT', 'TENSE', 'TONIGHT', 'BINGE', 'NEW', 'ME']) {
      const fits = pool.filter(MOOD_ART[m]), c = fits.find((y) => !used.has(keyOf(y))) || fits.find((y) => !Object.values(art).includes(y));
      if (c && moods.includes(m)) { art[m] = c; used.add(keyOf(c)); }
    }
    return `<section class="x-moods"><h2>${t('X_MOOD')}</h2><div class="x-moodgrid">${moods.map((m) => `<button class="x-mood" data-mood="${m}">${art[m] ? `<img src="${esc(sized(art[m].background, 'w780'))}" alt="" loading="lazy" onerror="this.remove()">` : ''}<span class="x-mood-icon">${MOOD_ICONS[m]}</span><b>${t(`X_AI_${m}`)}</b></button>`).join('')}</div></section>`;
  }

  function drawHome() {
    const el = box();
    if (!el || !home) return;
    const restore = navigation.remember(el), list = spots(), h = list.find((c) => keyOf(c) === spot) || list[0];
    setAmbient(h?.background || null);
    const panel = options.ai ? moodsHtml(list) : '';
    const rows = home.rows.map((r) => row(rowTitle(r), r.items)), people = peopleHtml();
    el.innerHTML = `${home.history === 'none' ? `<p class="muted">${t('X_NEW')}</p>` : ''}${heroHtml(list)}${panel}
      ${rows.slice(0, 1).join('')}${people ? `<section class="x-people">${people}</section>` : ''}<div id="x-shelves">${options.shelves.filter((s) => !s.hidden).map((s) => `<div data-shelf="${esc(s.id)}"></div>`).join('')}</div>${rows.slice(1).join('')}${stylesHtml()}`;
    restore();
    fillShelves();
  }
  const shelfCache = new Map();
  async function fillShelves() {
    const epoch = revision, body = box(), mine = request;
    for (const s of options.shelves.filter((x) => !x.hidden)) {
      const key = JSON.stringify([s.id, s.filters]);
      try {
        if (!shelfCache.has(key)) {
          const out = await api('/api/explore/search', { filters: s.filters });
          if (epoch !== revision || mine !== request || !body?.isConnected) return;
          shelfCache.set(key, out.results.slice(0, 20));
        }
      } catch (e) { continue; }
      const slot = box()?.querySelector(`[data-shelf="${CSS.escape(s.id)}"]`);
      const list = shelfCache.get(key);
      if (slot) homeSection(slot, list, () => list.length ? row(s.name, list) : '');
    }
  }

  function drawResults() {
    const el = box();
    if (!el) return;
    const restore = navigation.remember(el);
    el.innerHTML = results.length ? `<h2 class="section-title">${asked ? esc(t('X_AI_FOR', { x: asked })) : t('X_RESULTS')}</h2><div class="lgrid">${results.map(tileOf).join('')}</div>` : `<div class="empty"><h2>${t('X_NONE')}</h2><p class="muted">${t('X_NONE_HINT')}</p></div>`;
    if (next) el.insertAdjacentHTML('beforeend', `<button class="btn grey" id="x-more">${t('X_MORE')}</button>`);
    restore();
  }

  async function load(path, body, note) {
    const mine = ++request, el = box();
    const dynamic = path.includes('/home?') || path.endsWith('/ask') && body.personal;
    if (el) el.innerHTML = `<p class="muted" role="status">${note}</p>`;
    try {
      // If the feed moved during the first load, never paint that stale result.
      let out, started;
      do {
        started = revision;
        out = await api(path, body);
        if (mine !== request || !el?.isConnected) return null;
      } while ((dynamic || (path.endsWith('/ask') && out.ai && !out.filters?.text)) && started !== revision);
      return out;
    } catch (e) {
      if (mine === request && el?.isConnected) {
        box().innerHTML = `<p class="form-error">${esc(e.message)}</p><button class="btn grey" id="x-retry">Try again</button>`;
        $('#x-retry').onclick = () => run(path === '/api/explore/ask' ? body.text : '', Boolean(body?.personal));
      }
      return null;
    }
  }
  /** Shows suggestions, or results as soon as a filter is set. A phrase goes to the server, which answers with filters too. */
  async function run(phrase = '', personal = false) {
    setAmbient(null); asked = ''; ready = false; personalQuery = null;
    if (phrase) {
      const query = { text: phrase, type: f.type, personal };
      const out = await load('/api/explore/ask', query, t(options.ai ? 'X_AI_WAIT' : 'X_SEARCHING'));
      if (!out) return;
      if (!out.filters.text && (personal || out.personal)) personalQuery = query;
      f = { ...blank(), ...out.filters }; category = '';
      results = out.results; next = out.nextPage;
      if (out.ai) asked = phrase; else if (personal) { asked = ''; toast(t('X_AI_OFF')); }
      drawFilters(); drawResults();
      if (personal) navigation.focus($('.x-tile a', box()) || $('#x-q'));
    } else if (filtered()) {
      const out = await load('/api/explore/search', { filters: f }, t('X_SEARCHING'));
      if (!out) return;
      results = out.results; next = out.nextPage; drawResults();
    } else {
      results = null;
      if (!home || homeType !== f.type || Date.now() - homeAt > 10 * 60_000) {
        const type = f.type, out = await load(`/api/explore/home?type=${type}`, undefined, t('X_LOADING'));
        if (!out) return;
        home = out; homeAt = Date.now(); homeType = type;
      } else ++request;
      drawHome();
    }
    ready = true;
  }
  async function more(button) {
    const mine = request, from = results.length;
    button.disabled = true;
    try {
      const out = await api('/api/explore/search', { filters: f, page: next });
      if (mine !== request) return;
      const have = new Set(results.map((c) => c.mediaType + c.tmdbId));
      results.push(...out.results.filter((c) => !have.has(c.mediaType + c.tmdbId))); next = out.nextPage;
      drawResults();
      navigation.focus(box().querySelectorAll('.x-tile a')[from] || $('#x-more'));
    } catch (e) { button.disabled = false; toast(e.message); }
  }

  const change = (focus) => { closeSuggest(); drawFilters(focus); run(); };
  function pick(title, list, chosen, multi, done) {
    const mark = (on) => (on ? ICON.ok : '<svg viewBox="0 0 24 24"></svg>');
    sheet(`<h3>${esc(title)}</h3>${list.map(([v, name, sub]) => `<button class="opt${sub ? ' x-sub' : ''}" data-v="${esc(v)}" aria-pressed="${chosen.includes(v)}">${mark(chosen.includes(v))}<span>${esc(name)}</span></button>`).join('')}`);
    actionSheet.querySelectorAll('[data-v]').forEach((b) => { b.onclick = () => { closeSheet(); const v = b.dataset.v; done(!multi ? v : chosen.includes(v) ? chosen.filter((x) => x !== v) : [...chosen, v]); }; });
    navigation.focus(actionSheet.querySelector('[aria-pressed="true"]') || actionSheet.querySelector('.opt'));
  }
  /** A category made on this player with the name of a built-in one adds its own titles to it. */
  const twin = (x) => custom.find((c) => [x.id, x.label, x.el].some((n) => n.toLowerCase() === c.name.toLowerCase()));
  function setTheme(v) {
    Object.assign(f, { theme: '', words: [], include: [], exclude: [] }); category = '';
    const mine = custom.find((c) => `c:${c.id}` === v), theme = options.themes.find((x) => x.id === v);
    if (mine) { f.words = mine.keywords.slice(0, 12); f.include = mine.titles.slice(0, 100); category = mine.name; }
    else if (theme) { f.theme = v; f.include = (twin(theme)?.titles || []).slice(0, 100); }
  }
  function openFilter(key) {
    const back = `[data-filter="${key}"]`, genres = options.genres.map((g) => [g.id, xGenre(g.id)]).sort((a, b) => a[1].localeCompare(b[1]));
    if (key === 'theme') {
      const list = [['', t('X_ANY')]];
      for (const x of options.themes.filter((y) => !y.parent)) { list.push([x.id, themeName(x)]); for (const y of options.themes.filter((z) => z.parent === x.id)) list.push([y.id, themeName(y), true]); }
      for (const c of custom) if (!options.themes.some((x) => twin(x) === c)) list.push([`c:${c.id}`, c.name]);
      const mine = custom.find((c) => c.name === category);
      pick(t('X_CATEGORY'), list, [mine ? `c:${mine.id}` : f.theme], false, (v) => { setTheme(v); change(back); });
    } else if (key === 'genres' || key === 'without') pick(t(key === 'genres' ? 'X_GENRE' : 'X_WITHOUT'), genres, f[key], true, (v) => {
      f[key] = v.slice(-4); const other = key === 'genres' ? 'without' : 'genres'; f[other] = f[other].filter((g) => !f[key].includes(g)); change(back); });
    else if (key === 'providers') pick(t('X_PROVIDER'), options.providers.map((p) => [p.id, p.label]), f.providers, true, (v) => { f.providers = v; change(back); });
    else if (key === 'years') pick(t('X_YEAR'), years(), [yearValue()], false, (v) => { const [a, b] = v.split('-'); f.from = +a || null; f.to = +b || null; change(back); });
    else if (key === 'minRating') pick(t('X_RATING'), [['0', t('X_ANY')], ...[6, 7, 8].map((n) => [String(n), `${n}+`])], [String(f.minRating)], false, (v) => { f.minRating = +v; change(back); });
    else pick(t('X_SORT'), sorts(), [f.sort], false, (v) => { f.sort = v; change(back); });
  }

  function rate(id) {
    const c = cards.get(id), owner = account;
    if (!c) return;
    sheet(`<h3>${esc(t('X_OPINION', { x: c.title }))}</h3>${why(c) ? `<p class="sheet-copy">${esc(why(c))}</p>` : ''}${[['like', ICON.ok], ['dislike', ICON.x], ['seen', ICON.eye]].map(([v, icon]) => `<button class="opt" data-v="${v}" aria-pressed="${c.feedback === v}">${icon}<span>${t(`X_${v.toUpperCase()}`)}<span class="sub">${t(`X_${v.toUpperCase()}_DESC`)}</span></span></button>`).join('')}
      ${c.feedback ? `<button class="opt" data-v="">${ICON.refresh}<span>${t('X_UNDO')}</span></button>` : ''}`);
    actionSheet.querySelectorAll('[data-v]').forEach((b) => { b.onclick = async () => {
      const value = b.dataset.v || null;
      closeSheet();
      if (owner !== account) return;
      try { await api('/api/explore/feedback', { mediaType: c.mediaType, tmdbId: c.tmdbId, value }); } catch (e) { toast(e.message); return; }
      if (owner !== account) return;
      c.feedback = value;
      void refresh();
      if (!box()) return;
      toast(t('X_NOTED'));
      const gone = value === 'dislike' || value === 'seen', same = (x) => x.mediaType === c.mediaType && x.tmdbId === c.tmdbId;
      if (!gone) { box()?.querySelectorAll(`.x-why[data-rate="${id}"]`).forEach((x) => x.classList.toggle('on', value === 'like')); return; }
      if (results) results = results.filter((x) => !same(x));
      if (home) { home.picks = (home.picks || []).filter((x) => !same(x)); home.rows.forEach((r) => { r.items = r.items.filter((x) => !same(x)); }); if (home.hero && same(home.hero)) home.hero = home.rows.flatMap((r) => r.items).find((x) => x.background) || null; }
      const tiles = [...(box()?.querySelectorAll('.x-tile') || [])], at = tiles.findIndex((x) => x.dataset.x === id);
      if (results) drawResults(); else drawHome();
      navigation.focus(box()?.querySelectorAll('.x-tile a')[Math.max(0, at)] || $('#x-q'));
    }; });
    navigation.focus(actionSheet.querySelector('.opt'));
  }

  const saveShelves = async (list) => { options.shelves = (await api('/api/explore/shelves', { shelves: list })).shelves; };
  function saveRow() {
    const name = [[...f.directors, ...f.people].map((p) => p.name).join(', '), categoryName(), f.genres.map(xGenre).join(', '), f.without.length ? t('X_WITHOUT_X', { x: f.without.map(xGenre).join(', ') }) : '', f.providers.map((p) => options.providers.find((x) => x.id === p)?.label).join(', '), yearValue() && yearName(), f.text].filter(Boolean).join(' · ') || t('X_TITLE');
    sheet(`<h3>${t('X_SAVE')}</h3><div class="sheet-copy"><label class="searchbox"><input id="x-name" maxlength="60" aria-label="${t('X_SAVE_NAME')}" value="${esc(name.slice(0, 60))}"></label><button class="btn blue" id="x-save">${t('X_SAVE')}</button></div>`);
    $('#x-save').onclick = async () => {
      const value = $('#x-name').value.trim();
      if (!value) return;
      try { await saveShelves([...options.shelves, { name: value, filters: f, hidden: false }]); closeSheet(); toast(t('X_SAVED')); } catch (e) { toast(e.message); }
    };
    navigation.focus($('#x-save'));
  }
  function manageRows() {
    const list = options.shelves;
    sheet(`<h3>${t('X_ROWS')}</h3>${list.length ? list.map((s, i) => `<div class="x-manage"><span${s.hidden ? ' class="muted"' : ''}>${esc(s.name)}</span>${i ? `<button class="chip" data-do="up" data-i="${i}">${t('X_UP')}</button>` : ''}<button class="chip" data-do="hide" data-i="${i}">${t(s.hidden ? 'X_SHOW' : 'X_HIDE')}</button><button class="chip" data-do="delete" data-i="${i}">${t('X_DELETE')}</button></div>`).join('') : `<p class="sheet-copy">${t('X_ROWS_EMPTY')}</p>`}`);
    actionSheet.querySelectorAll('[data-do]').forEach((b) => { b.onclick = async () => {
      const i = +b.dataset.i, copy = list.map((s) => ({ ...s }));
      if (b.dataset.do === 'up') copy.splice(i - 1, 0, ...copy.splice(i, 1));
      else if (b.dataset.do === 'hide') copy[i].hidden = !copy[i].hidden;
      else copy.splice(i, 1);
      try { await saveShelves(copy); } catch (e) { toast(e.message); return; }
      manageRows(); if (!results) drawHome();
    }; });
  }

  // ---------------------------------------------------------------- the field
  let timer, suggestion = 0;
  const closeSuggest = () => { clearTimeout(timer); ++suggestion; const el = $('#x-suggest'); if (el) { el.hidden = true; el.innerHTML = ''; } };
  async function suggest(q) {
    const mine = ++suggestion, el = $('#x-suggest');
    if (q.length < 2) { closeSuggest(); return; }
    let out = { chips: [], people: [], titles: [] };
    try { out = await api(`/api/explore/suggest?q=${encodeURIComponent(q)}`); } catch (e) { /* the phrase can still be sent */ }
    if (mine !== suggestion || !el?.isConnected) return;
    const kinds = { theme: 'X_CATEGORY', genre: 'X_GENRE', provider: 'X_PROVIDER' };
    const name = (c) => (c.kind === 'genre' ? xGenre(c.id) : c.kind === 'theme' ? themeName(options.themes.find((x) => x.id === c.id)) : options.providers.find((x) => x.id === c.id)?.label);
    const item = (attrs, icon, text, sub) => `<button class="opt" ${attrs}>${icon}<span>${esc(text)}<span class="sub">${esc(sub)}</span></span></button>`;
    el.innerHTML = out.chips.filter(name).map((c) => item(`data-kind="${c.kind}" data-id="${c.id}"`, ICON.ok, name(c), t(kinds[c.kind]))).join('')
      + out.people.slice(0, 3).map((p) => item(`data-kind="person" data-id="${p.id}"`, p.photo ? `<img src="${esc(p.photo)}" alt="">` : ICON.ok, p.name, [t(p.role === 'Directing' ? 'X_DIRECTOR' : p.role === 'Acting' ? 'X_ACTOR' : 'X_PERSON'), ...p.known].join(' · '))).join('')
      + out.titles.slice(0, 4).map((m) => item(`data-kind="title" data-name="${esc(m.title)}"`, m.poster ? `<img src="${esc(m.poster)}" alt="">` : ICON.search, m.title, [typeName(m.mediaType), m.year].filter(Boolean).join(' · '))).join('')
      + item('data-kind="title"', ICON.search, t('X_BY_TITLE', { q }), '') + item('data-kind="ask"', SPARK, t('X_ASK', { q }), t(options.ai ? 'X_ASK_AI' : 'X_ASK_PLAIN'));
    el.hidden = false;
    el.querySelectorAll('.opt').forEach((b) => { b.onclick = () => {
      const { kind, id, name: value } = b.dataset;
      if (kind === 'ask') { ask(q); return; }
      if (kind === 'person') {
        const p = out.people.find((x) => x.id === +id), who = p.role === 'Directing' ? 'director' : 'actor';
        faces.set(`${who}:${p.id}`, { id: p.id, name: p.name, photo: p.photo, titles: p.known, role: who });
        typed = $('#x-q').value = ''; closeSuggest(); person(`${who}:${p.id}`); return;
      }
      if (kind === 'theme') setTheme(id);
      else if (kind === 'genre') { f.genres = [...new Set([...f.genres, id])].slice(-4); f.without = f.without.filter((g) => g !== id); }
      else if (kind === 'provider') f.providers = [...new Set([...f.providers, id])];
      else f = { ...blank(), type: f.type, text: value || q }, category = '';
      if (kind !== 'title') f.text = '';
      typed = $('#x-q').value = '';
      change('[data-drop],[data-clear]');
    }; });
  }
  function ask(q) { typed = ''; if ($('#x-q')) { $('#x-q').value = ''; $('#x-q').blur(); } closeSuggest(); run(q); }

  function onClick(event) {
    const b = event.target.closest('button');
    if (!b) return;
    const d = b.dataset;
    if (d.style) { const [kind, id] = d.style.split(':'); show(kind === 'theme' ? { theme: id, minRating: 6 } : { genres: [id], minRating: 6 }); }
    else if (d.role) { role = d.role; $('.x-people', box()).innerHTML = peopleHtml(); navigation.focus(box().querySelector(`[data-role="${role}"]`)); }
    else if (d.person) person(d.person);
    else if ('filters' in d) { open = !open; drawFilters(open ? '#x-chips button' : '[data-filters]'); }
    else if (d.spot) { // A tap first shows the title; OK on the remote, or a second tap, opens it.
      const fresh = event.detail > 0 && performance.now() - spotAt < 700;
      if (b.getAttribute('aria-current') !== 'true') showSpot(d.spot); else if (!fresh) $('.x-hero .btn.white', box()).click();
    } else if (d.mood) run(t(`X_AI_${d.mood}`), true);
    else if (d.rate) rate(d.rate);
    else if (b.id === 'x-more') more(b);
    else if (d.type) { f.type = d.type; change(`[data-type="${d.type}"]`); }
    else if (d.filter) openFilter(d.filter);
    else if ('unseen' in d) { f.unseen = !f.unseen; change('[data-unseen]'); }
    else if (d.drop) { if (d.drop === 'text') f.text = ''; else if (d.drop[0] === 'd') f.directors = f.directors.filter((p) => `d${p.id}` !== d.drop); else f.people = f.people.filter((p) => p.id !== +d.drop); change('[data-drop],[data-type]'); }
    else if ('save' in d) saveRow();
    else if ('clear' in d) { f = { ...blank(), type: f.type }; category = ''; change('[data-type]'); }
  }

  let revision = 0, personalQuery = null, ready = false;
  const identity = s => s.signedIn ? `${s.instanceId || s.server}/${s.profileId || s.profile}` : '';
  function switchAccount(who) {
    if (who === account) return false;
    account = who; ++request; closeSuggest();
    home = results = next = personalQuery = options = null;
    homeAt = 0; cards.clear(); shelfCache.clear(); f = blank();
    category = asked = typed = spot = ''; faces.clear();
    if ($('#x-q')) $('#x-q').value = '';
    return true;
  }

  // Home and Search 2.0 share the server's ranked page. Only refresh on an event or visit.
  async function refresh() {
    const epoch = ++revision, slot = $('#home-picks'), body = box(), query = request;
    homeAt = 0; shelfCache.clear();
    if (!slot && !body) return;
    try {
      const status = await api('/api/server/status');
      if (epoch !== revision || !(slot || body).isConnected) return;
      if (switchAccount(identity(status))) {
        if (slot) homeSection(slot, [], () => '');
        if (body && status.signedIn) { await page(); return; }
      }
      if (!status.signedIn) {
        if (body) { $('#x-filters').replaceChildren(); body.textContent = t('X_NEW'); }
        return;
      }
      if (slot) {
        const out = await api('/api/explore/home?type=all');
        if (epoch !== revision || !slot.isConnected) return;
        const list = out.history === 'ok' ? (out.picks || []) : [];
        slot.onclick = onClick;
        homeSection(slot, list, () => list.length ? row(t('X_PICK'), list) : '');
        home = out; homeType = 'all'; homeAt = Date.now();
        return;
      }
      if (!ready || query !== request || (results && !personalQuery)) return;
      const type = f.type, current = personalQuery;
      const out = current ? await api('/api/explore/ask', current) : await api(`/api/explore/home?type=${type}`);
      if (epoch !== revision || query !== request || !body.isConnected) return;
      if (current) {
        if (JSON.stringify(results) !== JSON.stringify(out.results)) {
          results = out.results; next = out.nextPage; asked = out.ai ? current.text : ''; drawResults();
        }
      } else {
        const changed = homeType !== type || JSON.stringify(home) !== JSON.stringify(out);
        home = out; homeType = type; homeAt = Date.now();
        if (changed) drawHome(); else void fillShelves();
      }
    } catch { /* Offline or older server: keep the current profile's last good view. */ }
  }

  async function page() {
    ++revision; ++request; ready = false;
    window.titleSource = 'explore';
    const mic = APP && window.Android.voiceSearch ? `<button class="mic" id="x-mic" aria-label="${t('X_MIC')}" title="${t('X_MIC')}">${ICON.mic}</button>` : '';
    $('#app').innerHTML = `${pageHeader(t('X_TITLE'), { brand: true, action: `<button class="header-action" id="x-rows">${t('X_ROWS')}</button>` })}<div class="page x-page" id="x-page">
      <div class="x-field"><div class="searchrow"><label class="searchbox">${ICON.search}<input id="x-q" type="search" maxlength="300" autocomplete="off" placeholder="${esc(t('X_FIELD'))}" aria-label="${esc(t('X_FIELD'))}" value="${esc(typed)}"></label>${mic}</div><div id="x-suggest" hidden></div></div>
      <div id="x-filters"></div><div id="x-body" aria-live="polite"><p class="muted">${t('X_LOADING')}</p></div></div>`;
    const input = $('#x-q');
    if ($('#x-mic')) $('#x-mic').onclick = () => window.Android.voiceSearch();
    input.oninput = () => { typed = input.value; clearTimeout(timer); timer = setTimeout(() => suggest(typed.trim()), 300); };
    input.onkeydown = (e) => { if (e.key === 'Enter' && input.value.trim()) { e.preventDefault(); ask(input.value.trim()); } };
    $('#x-page').onclick = onClick;
    $('#x-page').addEventListener('focusin', (e) => { const b = e.target.closest('[data-spot]'); if (b) showSpot(b.dataset.spot); });
    const [server, mine, status] = await Promise.all([api('/api/explore/options'), api('/api/categories').catch(() => ({ categories: [] })), api('/api/server/status').catch(() => ({}))]);
    if (!input.isConnected) return;
    switchAccount(identity(status));
    options = server; custom = (mine.categories || []).filter((c) => c.titles?.length || c.keywords?.length);
    if (!$('#x-page')) return;
    $('#x-rows').onclick = manageRows;
    drawFilters();
    if (results && (filtered() || asked || personalQuery)) {
      drawResults(); ready = true;
      if (personalQuery) void refresh();
    } else await run();
  }
  return { page, refresh, personButton, voice: (q) => ask(String(q).slice(0, 300)) };
})();