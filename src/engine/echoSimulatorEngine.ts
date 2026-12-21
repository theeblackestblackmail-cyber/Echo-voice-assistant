export type VoiceState = 'idle' | 'listening' | 'thinking' | 'speaking';

export interface SimNote {
  id: string;
  title: string;
  items: string[];
  isChecklist: boolean;
}

export interface SimRoutine {
  id: string;
  name: string;
  triggerPhrase: string;
  steps: string[];
}

export interface SimHistoryEntry {
  id: string;
  commandText: string;
  responseText: string;
  timestamp: number;
}

export interface SimPhoneState {
  assistantName: string;
  userName: string;
  homeAddress: string;
  flashlightOn: boolean;
  dndOn: boolean;
  volume: number;
  brightness: number;
  ringerMode: 'Normal' | 'Vibrate' | 'Silent';
  batteryPct: number;
  charging: boolean;
  storageFreeGb: number;
  storageTotalGb: number;
  wakeWordEnabled: boolean;
  startOnBoot: boolean;
  ownerVoiceOnly: boolean;
  ownerVoiceEnrolled: boolean;
  batteryFriendlyWake: boolean;
  nowBarEnabled: boolean;
  accentColorHex: string;
  ttsRate: number;
  languageTag: string;
  autoTranslateCommands: boolean;
  smartModeEnabled: boolean;
  smartApiKey: string;
  smartEndpoint: string;
  notes: SimNote[];
  routines: SimRoutine[];
}

export const ECHO_ACTION_DICTATE_NOTES = '@DICTATE_NOTES';

export interface SupportedLanguage {
  tag: string;
  label: string;
}

export const SUPPORTED_LANGUAGES: SupportedLanguage[] = [
  { tag: 'en-US', label: 'English (US)' },
  { tag: 'en-GB', label: 'English (UK)' },
  { tag: 'es-ES', label: 'Spanish' },
  { tag: 'fr-FR', label: 'French' },
  { tag: 'de-DE', label: 'German' },
  { tag: 'pt-BR', label: 'Portuguese' },
  { tag: 'it-IT', label: 'Italian' },
  { tag: 'sw-KE', label: 'Swahili' },
  { tag: 'ar-SA', label: 'Arabic' },
  { tag: 'hi-IN', label: 'Hindi' },
  { tag: 'zh-CN', label: 'Chinese' },
  { tag: 'ja-JP', label: 'Japanese' },
  { tag: 'ko-KR', label: 'Korean' },
  { tag: 'ru-RU', label: 'Russian' },
  { tag: 'tr-TR', label: 'Turkish' },
];

export type SimRichCard =
  | {
      type: 'weather';
      location: string;
      tempC: number;
      condition: string;
      highC: number;
      lowC: number;
      rainProb: number;
    }
  | { type: 'contact'; name: string; phone: string }
  | { type: 'map'; title: string; subtitle: string; url: string }
  | { type: 'timer'; id: string; label: string; totalSeconds: number; remainingSeconds: number; running: boolean }
  | { type: 'notelist'; title: string; items: string[]; isChecklist: boolean }
  | { type: 'status'; title: string; metrics: Array<[string, string]> }
  | { type: 'web'; title: string; snippet: string; url: string };

export interface PendingConfirmation {
  title: string;
  message: string;
  confirmLabel: string;
  onConfirm: () => EngineOutput;
}

export interface PendingFollowUp {
  slot: string;
  prompt: string;
  originalText: string;
}

export interface SimUndoAction {
  label: string;
  run: (state: SimPhoneState) => { nextState: SimPhoneState; message: string };
}

export interface EngineOutput {
  success: boolean;
  spokenText: string;
  displayText: string;
  nextState: SimPhoneState;
  richCard?: SimRichCard;
  pendingConfirmation?: PendingConfirmation;
  pendingFollowUp?: PendingFollowUp;
  undo?: SimUndoAction;
  openCheatSheet?: boolean;
  openNotesDictation?: boolean;
  dictationSeedText?: string;
  detectedTranslation?: string;
}

const CONTACTS = [
  { name: 'Mom', phone: '+1 (555) 010-2040' },
  { name: 'Sarah Jenkins', phone: '+1 (555) 014-8821' },
  { name: 'Alex Rivera', phone: '+1 (555) 019-3312', email: 'alex@example.org' },
  { name: 'John Park', phone: '+1 (555) 017-5509' },
  { name: 'Lisa Chen', phone: '+1 (555) 012-7743' },
];

const INSTALLED_APPS = [
  'Spotify',
  'YouTube Music',
  'YouTube',
  'WhatsApp',
  'Snapchat',
  'Instagram',
  'TikTok',
  'Telegram',
  'Google Maps',
  'Notes',
  'Clock',
  'Camera',
  'Calendar',
  'Files',
  'Settings',
];

function quickTranslateToEnglish(raw: string): string | null {
  const t = raw.trim();
  const lower = t.toLowerCase();
  const prefixes: Array<[string, string]> = [
    // Spanish
    ['llama a ', 'call '],
    ['llamar a ', 'call '],
    ['abre ', 'open '],
    ['abrir ', 'open '],
    ['pon una alarma', 'set an alarm'],
    ['toma una nota ', 'take a note: '],
    ['toma una nota:', 'take a note:'],
    // French
    ['appelle ', 'call '],
    ['appeler ', 'call '],
    ['ouvre ', 'open '],
    ['ouvrir ', 'open '],
    ['prends une note ', 'take a note: '],
    // German
    ['ruf ', 'call '],
    ['öffne ', 'open '],
    ['oeffne ', 'open '],
    ['mach eine notiz ', 'take a note: '],
    // Portuguese
    ['ligar para ', 'call '],
    ['liga para ', 'call '],
    ['abra ', 'open '],
    // Italian
    ['chiama ', 'call '],
    ['apri ', 'open '],
    // Swahili
    ['fungua ', 'open '],
    ['piga simu ', 'call '],
    ['piga ', 'call '],
    ['andika dokezo ', 'take a note: '],
    ['anza kuandika ', 'start dictating '],
  ];
  for (const [src, dst] of prefixes) {
    if (lower.startsWith(src)) {
      return dst + t.slice(src.length);
    }
  }
  return null;
}

function normalize(s: string): string {
  return s
    .toLowerCase()
    .replace(/[^a-z0-9\s]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function levenshtein(a: string, b: string): number {
  const m = a.length;
  const n = b.length;
  const dp = Array.from({ length: m + 1 }, () => new Array<number>(n + 1).fill(0));
  for (let i = 0; i <= m; i++) dp[i][0] = i;
  for (let j = 0; j <= n; j++) dp[0][j] = j;
  for (let i = 1; i <= m; i++) {
    for (let j = 1; j <= n; j++) {
      const cost = a[i - 1] === b[j - 1] ? 0 : 1;
      dp[i][j] = Math.min(dp[i - 1][j] + 1, dp[i][j - 1] + 1, dp[i - 1][j - 1] + cost);
    }
  }
  return dp[m][n];
}

function fuzzyFind<T>(query: string, items: T[], getLabel: (t: T) => string, threshold = 0.56): T | undefined {
  const q = normalize(query);
  if (!q) return undefined;
  let best: { item: T; score: number } | undefined;
  for (const item of items) {
    const c = normalize(getLabel(item));
    let score = 0;
    if (q === c) score = 1;
    else if (c.startsWith(q) || q.startsWith(c)) score = 0.92;
    else if (c.includes(q) || q.includes(c)) score = 0.85;
    else {
      const dist = levenshtein(q, c);
      score = 1 - dist / Math.max(q.length, c.length);
    }
    if (score >= threshold && (!best || score > best.score)) {
      best = { item, score };
    }
  }
  return best?.item;
}

export async function runEchoCommand(
  rawInput: string,
  state: SimPhoneState,
  pendingConf: PendingConfirmation | null,
  pendingFollowUp: PendingFollowUp | null
): Promise<EngineOutput> {
  const text = rawInput.trim();
  const lower = text.toLowerCase();

  if (pendingConf) {
    const norm = normalize(text);
    if (['yes', 'yeah', 'yep', 'confirm', 'send', 'send it', 'ok', 'okay'].includes(norm)) {
      return pendingConf.onConfirm();
    }
    if (['no', 'nope', 'cancel', 'stop', 'nevermind'].includes(norm)) {
      return { success: true, spokenText: 'Okay, cancelled.', displayText: 'Okay, cancelled.', nextState: state };
    }
  }

  if (pendingFollowUp) {
    if (pendingFollowUp.originalText === 'call') {
      return runEchoCommand(`call ${text}`, state, null, null);
    }
  }

  // Auto-translate non-English command prefixes to English when enabled
  let effectiveText = text;
  let detectedTranslation: string | undefined;
  if (state.autoTranslateCommands) {
    const normalized = quickTranslateToEnglish(text);
    if (normalized) {
      effectiveText = normalized;
      detectedTranslation = normalized;
    }
  }

  // Custom commands / routines (fuzzy threshold matches Android)
  const matchedRoutine = fuzzyFind(effectiveText, state.routines, (r) => r.triggerPhrase, 0.72);
  if (matchedRoutine) {
    let cur = state;
    const speeches: string[] = [];
    let firstCard: SimRichCard | undefined;
    let shouldDictate = false;
    for (const step of matchedRoutine.steps) {
      const stepLower = step.trim().toLowerCase();
      if (
        step.trim() === ECHO_ACTION_DICTATE_NOTES ||
        stepLower.includes('start dictating') ||
        (stepLower.includes('open notes') && stepLower.includes('dictat'))
      ) {
        shouldDictate = true;
        speeches.push('Opening Notes and starting live dictation.');
        continue;
      }
      const res = await runSingleCommand(step, cur);
      cur = res.nextState;
      speeches.push(res.spokenText);
      if (!firstCard && res.richCard) firstCard = res.richCard;
      if (res.openNotesDictation) shouldDictate = true;
    }
    const combined = speeches.join(' ');
    return {
      success: true,
      spokenText: combined,
      displayText: `Command "${matchedRoutine.name}": ${combined}`,
      nextState: cur,
      richCard: firstCard,
      openNotesDictation: shouldDictate || undefined,
      detectedTranslation,
    };
  }

  const out = await runSingleCommand(effectiveText, state);
  return detectedTranslation ? { ...out, detectedTranslation } : out;
}

async function runSingleCommand(rawText: string, state: SimPhoneState): Promise<EngineOutput> {
  const text = rawText.trim();
  const lower = text.toLowerCase();

  // Help / Cheat sheet
  if (lower.includes('what can you do') || lower === 'help') {
    return {
      success: true,
      spokenText: 'I can call or text contacts, set timers, play music, check the weather, navigate, take notes, and run your routines.',
      displayText: 'Try asking me to call someone, set a timer, check the weather, add to a list, or run a routine.',
      nextState: state,
      openCheatSheet: true,
    };
  }

  // Call without target -> follow up
  if (lower === 'call' || lower === 'make a call') {
    return {
      success: true,
      spokenText: 'Who should I call?',
      displayText: 'Who should I call?',
      nextState: state,
      pendingFollowUp: { slot: 'callee', prompt: 'Who should I call?', originalText: 'call' },
    };
  }

  // Compound: "open the phone app and search <name> and call" / "open phone and call <name>"
  const openPhoneAndCallMatch = text.match(
    /^open\s+(?:the\s+|my\s+)?(?:phone|dialer|contacts)(?:\s+app)?\s+(?:and\s+|then\s+)(?:search(?:\s+for)?\s+|find\s+|look\s+up\s+)?(?:(.+?)\s+and\s+(?:call|dial|ring)(?:\s+(?:them|him|her))?|(?:call|dial|ring)\s+(.+))$/i
  );
  if (openPhoneAndCallMatch) {
    const target = (openPhoneAndCallMatch[1] || openPhoneAndCallMatch[2] || '').trim();
    if (target) {
      return runSingleCommand(`call ${target}`, state);
    }
  }

  // Call target
  if (lower.startsWith('call ') || lower.startsWith('dial ')) {
    const target = text.replace(/^(call|dial)\s+/i, '').trim();
    if (/^[\d\s\-+()]{3,}$/.test(target)) {
      return {
        success: true,
        spokenText: `Calling ${target}.`,
        displayText: `Calling ${target}…`,
        nextState: state,
        richCard: { type: 'contact', name: target, phone: target },
      };
    }
    if (lower.includes('missed call')) {
      return {
        success: true,
        spokenText: 'Calling your last missed call, Sarah Jenkins.',
        displayText: 'Calling your last missed call, Sarah Jenkins…',
        nextState: state,
        richCard: { type: 'contact', name: 'Sarah Jenkins', phone: '+1 (555) 014-8821' },
      };
    }
    const contact = fuzzyFind(target, CONTACTS, (c) => c.name);
    if (!contact) {
      return {
        success: false,
        spokenText: `I couldn't find ${target} in your contacts.`,
        displayText: `I couldn't find "${target}" in your contacts.`,
        nextState: state,
      };
    }
    return {
      success: true,
      spokenText: `Calling ${contact.name}.`,
      displayText: `Calling ${contact.name}…`,
      nextState: state,
      richCard: { type: 'contact', name: contact.name, phone: contact.phone },
    };
  }

  // SMS with confirmation
  const smsMatch = text.match(/^(?:text|sms|message)\s+([a-zA-Z\s]+?)(?:\s+(?:saying|that|:)\s*|\s+)(.+)$/i);
  if (smsMatch) {
    const target = smsMatch[1].trim();
    const body = smsMatch[2].trim();
    const contact = fuzzyFind(target, CONTACTS, (c) => c.name);
    if (!contact) {
      return {
        success: false,
        spokenText: `I couldn't find ${target} in your contacts.`,
        displayText: `No contact matching "${target}".`,
        nextState: state,
      };
    }
    return {
      success: true,
      spokenText: `Send "${body}" to ${contact.name}?`,
      displayText: `Confirm SMS to ${contact.name}: "${body}"`,
      nextState: state,
      richCard: { type: 'contact', name: contact.name, phone: contact.phone },
      pendingConfirmation: {
        title: `Send text to ${contact.name}?`,
        message: `"${body}"`,
        confirmLabel: 'Send SMS',
        onConfirm: () => ({
          success: true,
          spokenText: `Message sent to ${contact.name}.`,
          displayText: `Sent to ${contact.name}: "${body}"`,
          nextState: state,
        }),
      },
    };
  }

  // Flashlight
  if (lower.includes('flashlight') || lower.includes('torch')) {
    const prev = state.flashlightOn;
    const target = lower.includes('off') ? false : lower.includes('on') ? true : !prev;
    const nextState = { ...state, flashlightOn: target };
    return {
      success: true,
      spokenText: target ? 'Torch turned on.' : 'Torch turned off.',
      displayText: target ? 'Torch turned on.' : 'Torch turned off.',
      nextState,
      undo: {
        label: 'Undo',
        run: (cur) => ({
          nextState: { ...cur, flashlightOn: prev },
          message: `Torch turned ${prev ? 'on' : 'off'}.`,
        }),
      },
    };
  }

  // Restricted Android actions -> honest explanation
  if (lower.includes('restart phone') || lower.includes('reboot')) {
    return {
      success: false,
      spokenText: 'Please use the power menu to restart your phone.',
      displayText: 'Android requires the power menu to restart your phone.',
      nextState: state,
    };
  }
  if (lower.includes('wi-fi') || lower.includes('wifi')) {
    return {
      success: true,
      spokenText: 'I opened your Wi-Fi settings panel.',
      displayText: 'Opened your Wi-Fi settings panel.',
      nextState: state,
    };
  }
  if (lower.includes('do not disturb')) {
    const enable = !lower.includes('off');
    return {
      success: true,
      spokenText: enable ? 'Do Not Disturb is now on.' : 'Do Not Disturb turned off.',
      displayText: enable ? 'Do Not Disturb is on.' : 'Do Not Disturb is off.',
      nextState: { ...state, dndOn: enable },
    };
  }
  if (lower.includes('volume up')) {
    const nextVol = Math.min(100, state.volume + 15);
    return {
      success: true,
      spokenText: `Volume set to ${nextVol}%.`,
      displayText: `Volume turned up to ${nextVol}%.`,
      nextState: { ...state, volume: nextVol },
    };
  }
  if (lower.includes('volume down')) {
    const nextVol = Math.max(0, state.volume - 15);
    return {
      success: true,
      spokenText: `Volume set to ${nextVol}%.`,
      displayText: `Volume turned down to ${nextVol}%.`,
      nextState: { ...state, volume: nextVol },
    };
  }

  // Device status
  if (lower.includes('battery')) {
    return {
      success: true,
      spokenText: `Battery is at ${state.batteryPct}%${state.charging ? ' and charging' : ''}.`,
      displayText: `BatteryManager: ${state.batteryPct}%`,
      nextState: state,
      richCard: {
        type: 'status',
        title: 'Battery',
        metrics: [
          ['Charge level', `${state.batteryPct}%`],
          ['Status', state.charging ? 'Charging' : 'On battery'],
        ],
      },
    };
  }
  if (lower.includes('storage')) {
    return {
      success: true,
      spokenText: `You have ${state.storageFreeGb.toFixed(1)} gigabytes free out of ${state.storageTotalGb} gigabytes.`,
      displayText: `StatFs internal storage: ${state.storageFreeGb.toFixed(1)} / ${state.storageTotalGb} GB`,
      nextState: state,
      richCard: {
        type: 'status',
        title: 'Internal Storage',
        metrics: [
          ['Available', `${state.storageFreeGb.toFixed(1)} GB`],
          ['Total', `${state.storageTotalGb} GB`],
        ],
      },
    };
  }
  if (lower.includes('phone model') || lower.includes('android version')) {
    return {
      success: true,
      spokenText: 'Echo supports Android 9 through Android 17.',
      displayText: 'Compatible with Android 9–17 (minSdk 28 · targetSdk 35)',
      nextState: state,
      richCard: {
        type: 'status',
        title: 'Device Compatibility',
        metrics: [
          ['Platform', 'Any Android Phone'],
          ['OS Support', 'Android 9–17 (API 28+)'],
        ],
      },
    };
  }

  // Wave Song ID (honest: audio fingerprinting requires Shazam / Google Sound Search on Android)
  if (
    lower.includes('what song is') ||
    lower.includes('which song is') ||
    lower.includes('identify this song') ||
    lower.includes('identify the song') ||
    lower.includes('recognize this song') ||
    (lower.includes('wave') && (lower.includes('song') || lower.includes('music') || lower.includes('listen')))
  ) {
    return {
      success: true,
      spokenText:
        'On Android, Wave hands off directly to Shazam or Google Sound Search to identify the playing song. The browser preview does not include audio-fingerprint song matching.',
      displayText:
        'Wave Song ID works on the Android APK by launching Shazam or Google Sound Search if installed. Audio-fingerprint matching is not bundled in the browser preview.',
      nextState: state,
    };
  }

  // Open notes & start live dictation (Wave / Claude-style composer)
  const dictateRegex =
    /(?:open\s+(?:the\s+)?(?:echo\s+app\s+(?:in\s+)?(?:the\s+)?)?(?:notes?|wave)(?:\s+(?:part|tab|section))?\s+(?:and\s+)?(?:start\s+)?(?:dictat(?:e|ing)|transcrib(?:e|ing)|record(?:ing)?)(?:\s+(?:this|that))?|(?:start\s+)?(?:dictat(?:e|ing)|transcrib(?:e|ing))(?:\s+in\s+(?:notes?|wave))?(?:\s+(?:this|that))?)(?:\s*[:,-]\s*(.+))?$/i;
  const dictateMatch = text.match(dictateRegex);
  if (
    dictateMatch ||
    lower === 'open wave' ||
    ((lower.includes('dictat') || lower.includes('transcrib')) &&
      (lower.includes('note') || lower.includes('echo') || lower.includes('idea') || lower.includes('wave')))
  ) {
    const seed = dictateMatch?.[1]?.trim() || '';
    return {
      success: true,
      spokenText: 'Opening Wave transcription in Notes. Go ahead, I am listening.',
      displayText: seed
        ? `Opened Wave transcription with: "${seed}"`
        : 'Opened Wave live voice transcription in Notes.',
      nextState: state,
      openNotesDictation: true,
      dictationSeedText: seed || undefined,
    };
  }

  // Open app (also handle "open spotify and play ..." and compound "open snapchat and show me ...")
  const openAndPlayMatch = text.match(/^open\s+([a-zA-Z0-9\s]+?)\s+and\s+play\s+(.+)$/i);
  if (openAndPlayMatch) {
    const appQuery = openAndPlayMatch[1].trim();
    const mediaQuery = openAndPlayMatch[2].trim();
    const app = fuzzyFind(appQuery, INSTALLED_APPS, (a) => a) || appQuery;
    return {
      success: true,
      spokenText: `Opening ${app} and playing ${mediaQuery}.`,
      displayText: `Opening ${app} and playing "${mediaQuery}"…`,
      nextState: state,
    };
  }
  if (lower.startsWith('open ')) {
    const rawQuery = text.replace(/^open\s+/i, '').trim();
    const compoundMatch = rawQuery.match(/^(.+?)\s+(?:and|then|,)\s+(.+)$/i);
    const appQuery = compoundMatch ? compoundMatch[1].trim() : rawQuery;
    const followAction = compoundMatch ? compoundMatch[2].trim() : '';
    const app = fuzzyFind(appQuery, INSTALLED_APPS, (a) => a);
    if (app) {
      if (followAction) {
        const msg = `Opening ${app}. For privacy and security, Android does not let voice assistants automatically read or tap inside ${app} (like "${followAction}").`;
        return {
          success: true,
          spokenText: `Opening ${app}. I cannot automatically tap or read inside ${app} for privacy reasons.`,
          displayText: msg,
          nextState: state,
        };
      }
      return {
        success: true,
        spokenText: `Opening ${app}.`,
        displayText: `Opening ${app}…`,
        nextState: state,
      };
    }
    return {
      success: false,
      spokenText: `I couldn't find an app named ${appQuery}.`,
      displayText: `I couldn't find an app named "${appQuery}".`,
      nextState: state,
    };
  }

  // Timer
  const timerMatch = text.match(/(?:set (?:a )?timer(?: for)?|timer for)\s+(\d+)\s*(seconds?|secs?|minutes?|mins?|hours?|hrs?)/i);
  if (timerMatch) {
    const n = parseInt(timerMatch[1], 10);
    const unit = timerMatch[2].toLowerCase();
    const secs = unit.startsWith('h') ? n * 3600 : unit.startsWith('m') ? n * 60 : n;
    const id = `timer_${Date.now()}`;
    return {
      success: true,
      spokenText: `Timer started for ${n} ${unit}.`,
      displayText: `Timer started for ${n} ${unit}.`,
      nextState: state,
      richCard: {
        type: 'timer',
        id,
        label: `${n} ${unit} timer`,
        totalSeconds: secs,
        remainingSeconds: secs,
        running: true,
      },
    };
  }

  // Notes & Lists
  const makeListMatch = text.match(/(?:make|create)\s+(?:a\s+)?(.+?)\s+list$/i);
  if (makeListMatch) {
    const title = makeListMatch[1].trim().replace(/^\w/, (c) => c.toUpperCase()) + ' List';
    const newNote: SimNote = { id: `note_${Date.now()}`, title, items: [], isChecklist: true };
    return {
      success: true,
      spokenText: `Created your ${title}.`,
      displayText: `Created your ${title}.`,
      nextState: { ...state, notes: [newNote, ...state.notes] },
      richCard: { type: 'notelist', title, items: [], isChecklist: true },
      undo: {
        label: 'Undo',
        run: (cur) => ({
          nextState: { ...cur, notes: cur.notes.filter((n) => n.id !== newNote.id) },
          message: `Deleted ${title}.`,
        }),
      },
    };
  }

  const addItemMatch = text.match(/add\s+(.+?)\s+to\s+(?:my\s+)?(.+?)(?:\s+list)?$/i);
  if (addItemMatch) {
    const item = addItemMatch[1].trim();
    const listQuery = addItemMatch[2].trim();
    const existing = fuzzyFind(listQuery, state.notes, (n) => n.title, 0.45);
    let updatedNotes: SimNote[];
    let targetTitle: string;
    let targetItems: string[];
    if (existing) {
      targetTitle = existing.title;
      targetItems = [...existing.items, item];
      updatedNotes = state.notes.map((n) => (n.id === existing.id ? { ...n, items: targetItems } : n));
    } else {
      targetTitle = listQuery.replace(/^\w/, (c) => c.toUpperCase()) + ' List';
      targetItems = [item];
      updatedNotes = [{ id: `note_${Date.now()}`, title: targetTitle, items: targetItems, isChecklist: true }, ...state.notes];
    }
    return {
      success: true,
      spokenText: `Added ${item} to ${targetTitle}.`,
      displayText: `Added "${item}" to ${targetTitle}.`,
      nextState: { ...state, notes: updatedNotes },
      richCard: { type: 'notelist', title: targetTitle, items: targetItems, isChecklist: true },
    };
  }

  const takeNoteMatch = text.match(/(?:take|make|save)\s+(?:a\s+)?note(?::|\s+that|\s+)(.+)$/i);
  if (takeNoteMatch) {
    const body = takeNoteMatch[1].trim();
    const title = body.split(' ').slice(0, 4).join(' ');
    const note: SimNote = { id: `note_${Date.now()}`, title, items: [body], isChecklist: false };
    return {
      success: true,
      spokenText: `Note saved: ${body}`,
      displayText: `Saved your note "${title}".`,
      nextState: { ...state, notes: [note, ...state.notes] },
      richCard: { type: 'notelist', title, items: [body], isChecklist: false },
    };
  }

  // Navigate
  if (lower === 'navigate home' || lower.startsWith('navigate ') || lower.startsWith('directions to') || lower.startsWith('find ')) {
    const dest =
      lower === 'navigate home'
        ? state.homeAddress || 'Home'
        : text.replace(/^(navigate to|navigate|directions to|find)\s+/i, '').trim();
    const url = `https://maps.google.com/?q=${encodeURIComponent(dest)}`;
    return {
      success: true,
      spokenText: `Starting Google Maps for ${dest}.`,
      displayText: `Maps Intent -> ${dest}`,
      nextState: state,
      richCard: { type: 'map', title: dest, subtitle: 'Google Maps route ready', url },
    };
  }

  // Tip & Math
  const tipMatch = text.match(/(\d+(?:\.\d+)?)\s*%\s*(?:tip\s+)?(?:on|of)\s*\$?(\d+(?:\.\d+)?)/i);
  if (tipMatch) {
    const pct = parseFloat(tipMatch[1]);
    const base = parseFloat(tipMatch[2]);
    const tip = base * (pct / 100);
    const total = base + tip;
    return {
      success: true,
      spokenText: `An ${pct}% tip on $${base.toFixed(2)} is $${tip.toFixed(2)}, making the total $${total.toFixed(2)}.`,
      displayText: `Tip: $${tip.toFixed(2)} · Total: $${total.toFixed(2)}`,
      nextState: state,
    };
  }

  if (lower.includes('flip a coin')) {
    const side = Math.random() < 0.5 ? 'Heads' : 'Tails';
    return { success: true, spokenText: `It landed on ${side}.`, displayText: side, nextState: state };
  }
  if (lower.includes('roll a dice') || lower.includes('roll a die')) {
    const n = Math.floor(Math.random() * 6) + 1;
    return { success: true, spokenText: `You rolled a ${n}.`, displayText: `Dice roll: ${n}`, nextState: state };
  }

  // Live Open-Meteo Weather
  if (lower.includes('weather') || lower.includes('rain tomorrow')) {
    const cityMatch = text.match(/weather\s+(?:in|for)\s+([a-zA-Z\s]+)/i);
    const city = cityMatch ? cityMatch[1].replace('?', '').trim() : state.homeAddress || 'London';
    try {
      const geoRes = await fetch(
        `https://geocoding-api.open-meteo.com/v1/search?name=${encodeURIComponent(city)}&count=1&language=en&format=json`
      );
      const geoJson = await geoRes.json();
      const first = geoJson?.results?.[0];
      if (!first) throw new Error('City not found');
      const wxRes = await fetch(
        `https://api.open-meteo.com/v1/forecast?latitude=${first.latitude}&longitude=${first.longitude}&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto&forecast_days=2`
      );
      const wx = await wxRes.json();
      const tempC = Math.round(wx.current.temperature_2m);
      const highC = Math.round(wx.daily.temperature_2m_max[0]);
      const lowC = Math.round(wx.daily.temperature_2m_min[0]);
      const rainProb = wx.daily.precipitation_probability_max[0] ?? 0;
      const cond = wmoCondition(wx.current.weather_code);
      const label = `${first.name}${first.country ? `, ${first.country}` : ''}`;
      const spoken = `In ${label}, it is ${tempC} degrees Celsius and ${cond.toLowerCase()}, with a high of ${highC} and a ${rainProb}% chance of rain.`;
      return {
        success: true,
        spokenText: spoken,
        displayText: spoken,
        nextState: state,
        richCard: { type: 'weather', location: label, tempC, condition: cond, highC, lowC, rainProb },
      };
    } catch {
      return {
        success: false,
        spokenText: `Couldn't fetch live weather for ${city} right now.`,
        displayText: 'Open-Meteo weather request failed.',
        nextState: state,
      };
    }
  }

  // Live Wikipedia
  const wikiMatch = text.match(/^(?:who is|who was|what is|tell me about)\s+(.+)$/i);
  if (wikiMatch) {
    const topic = wikiMatch[1].replace('?', '').trim();
    try {
      const res = await fetch(
        `https://en.wikipedia.org/api/rest_v1/page/summary/${encodeURIComponent(topic.replace(/\s+/g, '_'))}`
      );
      if (!res.ok) throw new Error('Not found');
      const data = await res.json();
      const short = String(data.extract || '').split('. ').slice(0, 2).join('. ');
      return {
        success: true,
        spokenText: short || `Found Wikipedia entry for ${data.title}.`,
        displayText: data.extract || data.title,
        nextState: state,
        richCard: {
          type: 'web',
          title: data.title,
          snippet: data.extract,
          url: data.content_urls?.desktop?.page || `https://en.wikipedia.org/wiki/${encodeURIComponent(topic)}`,
        },
      };
    } catch {
      // fall through
    }
  }

  // Live Currency (Frankfurter)
  const currMatch = text.match(/convert\s+(\d+(?:\.\d+)?)\s+([a-zA-Z]{3})\s+to\s+([a-zA-Z]{3})/i);
  if (currMatch) {
    const amt = parseFloat(currMatch[1]);
    const from = currMatch[2].toUpperCase();
    const to = currMatch[3].toUpperCase();
    try {
      const res = await fetch(`https://api.frankfurter.app/latest?amount=${amt}&from=${from}&to=${to}`);
      const data = await res.json();
      const out = data.rates?.[to];
      if (typeof out === 'number') {
        const msg = `${amt} ${from} is ${out.toFixed(2)} ${to}.`;
        return { success: true, spokenText: msg, displayText: msg, nextState: state };
      }
    } catch {
      // fall through
    }
  }

  // Extras
  if (lower.includes('joke')) {
    const joke = 'Why do programmers prefer dark mode? Because light attracts bugs.';
    return { success: true, spokenText: joke, displayText: joke, nextState: state };
  }
  if (lower.includes('fun fact')) {
    const fact = 'Octopuses have three hearts and blue copper-based blood.';
    return { success: true, spokenText: fact, displayText: fact, nextState: state };
  }
  if (lower.includes('play ')) {
    const query = text.replace(/^play\s+(?:some\s+)?/i, '').trim();
    return {
      success: true,
      spokenText: `Playing ${query}.`,
      displayText: `Playing ${query}…`,
      nextState: state,
    };
  }

  // Optional Smart Mode (BYO Gemini key in browser simulator)
  if (state.smartModeEnabled && state.smartApiKey.trim()) {
    try {
      const endpoint = state.smartEndpoint.trim() || 'https://generativelanguage.googleapis.com/v1beta/models';
      if (endpoint.includes('generativelanguage.googleapis.com')) {
        const res = await fetch(`${endpoint.replace(/\/$/, '')}/gemini-2.5-flash:generateContent?key=${state.smartApiKey.trim()}`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            contents: [{ parts: [{ text: `You are Echo, a concise Android voice assistant. Reply in 2 short sentences: ${text}` }] }],
          }),
        });
        const data = await res.json();
        const answer = data?.candidates?.[0]?.content?.parts?.[0]?.text;
        if (answer) {
          return { success: true, spokenText: answer, displayText: answer, nextState: state };
        }
      }
    } catch {
      // fall through to web search card
    }
  }

  // Fallback web search card
  return {
    success: true,
    spokenText: `Here is what I found for ${text}.`,
    displayText: `Here is a quick search for "${text}".`,
    nextState: state,
    richCard: {
      type: 'web',
      title: text,
      snippet: 'Tap to explore results privately in your browser.',
      url: `https://duckduckgo.com/?q=${encodeURIComponent(text)}`,
    },
  };
}

function wmoCondition(code: number): string {
  if (code === 0) return 'Clear sky';
  if (code <= 2) return 'Partly cloudy';
  if (code === 3) return 'Overcast';
  if (code <= 48) return 'Foggy';
  if (code <= 65) return 'Rain';
  if (code <= 75) return 'Snow';
  if (code >= 95) return 'Thunderstorms';
  return 'Mixed conditions';
}
