import React, {useEffect, useMemo, useState} from 'react';
import {
  ListTodo,
  Lock,
  Mic,
  Moon,
  Power,
  RotateCcw,
  Settings as SettingsIcon,
  Shield,
  Sparkles,
  Sun,
} from 'lucide-react';
import {ColorWheel, shiftHexHue} from './components/ColorWheel';
import {ChatMessage, EchoAssistantView} from './components/EchoAssistantView';
import {NotesView} from './components/NotesView';
import {RoutinesView} from './components/RoutinesView';
import {
  SimHistoryEntry,
  SimPhoneState,
  SUPPORTED_LANGUAGES,
} from './engine/echoSimulatorEngine';

type NavTab = 'echo' | 'notes' | 'routines' | 'settings';

const STORAGE_KEY_STATE = 'echo_assistant_state_v2';
const STORAGE_KEY_THEME = 'echo_assistant_dark_v2';
const STORAGE_KEY_HISTORY = 'echo_assistant_history_v2';

const DEFAULT_PHONE_STATE: SimPhoneState = {
  assistantName: 'Echo',
  userName: 'Friend',
  homeAddress: '',
  flashlightOn: false,
  dndOn: false,
  volume: 65,
  brightness: 70,
  ringerMode: 'Normal',
  batteryPct: 84,
  charging: false,
  storageFreeGb: 72.4,
  storageTotalGb: 128,
  wakeWordEnabled: true,
  startOnBoot: true,
  ownerVoiceOnly: true,
  ownerVoiceEnrolled: false,
  batteryFriendlyWake: true,
  nowBarEnabled: true,
  accentColorHex: '#7C3AED',
  ttsRate: 1.0,
  languageTag: 'en-US',
  autoTranslateCommands: true,
  smartModeEnabled: false,
  smartApiKey: '',
  smartEndpoint: 'https://generativelanguage.googleapis.com/v1beta/models',
  notes: [],
  routines: [
    {
      id: 'morning',
      name: 'Morning Briefing',
      triggerPhrase: 'morning briefing',
      steps: ["What's the weather today?", 'Tell me a fun fact'],
    },
  ],
};

function loadSavedState(): SimPhoneState {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY_STATE);
    if (!raw) return DEFAULT_PHONE_STATE;
    const parsed = JSON.parse(raw) as Partial<SimPhoneState>;
    return {...DEFAULT_PHONE_STATE, ...parsed};
  } catch {
    return DEFAULT_PHONE_STATE;
  }
}

function loadSavedTheme(): boolean {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY_THEME);
    if (raw === null) return true;
    return raw === 'dark';
  } catch {
    return true;
  }
}

function loadSavedHistory(): SimHistoryEntry[] {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY_HISTORY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

export default function App() {
  const [tab, setTab] = useState<NavTab>('echo');
  const [darkTheme, setDarkTheme] = useState<boolean>(() => loadSavedTheme());
  const [phoneState, setPhoneState] = useState<SimPhoneState>(() => loadSavedState());
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [history, setHistory] = useState<SimHistoryEntry[]>(() => loadSavedHistory());
  const [queuedCommand, setQueuedCommand] = useState<string | null>(null);
  const [pendingDictation, setPendingDictation] = useState<{seedText?: string} | null>(null);

  const accentHex = phoneState.accentColorHex;
  const secondaryHex = useMemo(() => shiftHexHue(accentHex, 42), [accentHex]);

  useEffect(() => {
    document.documentElement.classList.toggle('dark', darkTheme);
    try {
      window.localStorage.setItem(STORAGE_KEY_THEME, darkTheme ? 'dark' : 'light');
    } catch {
      // ignore storage errors
    }
  }, [darkTheme]);

  useEffect(() => {
    document.documentElement.style.setProperty('--echo-accent', accentHex);
    document.documentElement.style.setProperty('--echo-accent-2', secondaryHex);
  }, [accentHex, secondaryHex]);

  useEffect(() => {
    try {
      window.localStorage.setItem(STORAGE_KEY_STATE, JSON.stringify(phoneState));
    } catch {
      // ignore storage errors
    }
  }, [phoneState]);

  useEffect(() => {
    try {
      window.localStorage.setItem(STORAGE_KEY_HISTORY, JSON.stringify(history.slice(0, 40)));
    } catch {
      // ignore storage errors
    }
  }, [history]);

  const handleRecordHistory = (entry: SimHistoryEntry) => {
    setHistory((prev) => [entry, ...prev].slice(0, 40));
  };

  const handleRunRoutine = (triggerPhrase: string) => {
    setTab('echo');
    setQueuedCommand(triggerPhrase);
  };

  const glassDockClass = darkTheme ? 'liquid-glass-dark' : 'liquid-glass-light';
  const cardSurface = darkTheme
    ? 'bg-slate-900/65 border-white/8'
    : 'bg-white border-slate-200/90 shadow-xs';

  return (
    <div
      className={`min-h-dvh transition-colors duration-300 relative overflow-x-clip ${
        darkTheme ? 'bg-[#060911] text-slate-100' : 'bg-[#F5F6FA] text-slate-900'
      }`}
    >
      {/* Subtle ambient background tint reacting to chosen accent color */}
      <div
        aria-hidden="true"
        className="pointer-events-none fixed inset-0 -z-0 opacity-20 dark:opacity-18 transition-all duration-700"
        style={{
          background: darkTheme
            ? `radial-gradient(640px circle at 50% -10%, ${accentHex}55, transparent 62%), radial-gradient(480px circle at 85% 95%, ${secondaryHex}30, transparent 60%)`
            : `radial-gradient(640px circle at 50% -12%, ${accentHex}28, transparent 64%), radial-gradient(480px circle at 85% 95%, ${secondaryHex}20, transparent 60%)`,
        }}
      />

      {/* Minimal, balanced top header */}
      <header
        className={`sticky top-0 z-20 backdrop-blur-xl border-b transition-colors ${
          darkTheme
            ? 'bg-[#060911]/70 border-white/6'
            : 'bg-[#F5F6FA]/75 border-slate-900/6'
        }`}
      >
        <div className="max-w-3xl mx-auto px-5 h-15 flex items-center justify-between gap-4">
          <button
            type="button"
            onClick={() => setTab('echo')}
            className="text-lg font-display font-bold tracking-tight cursor-pointer inline-flex items-center gap-2.5 shrink-0"
          >
            <span
              className="w-2.5 h-2.5 rounded-full shadow-sm"
              style={{
                background: `linear-gradient(135deg, ${accentHex}, ${secondaryHex})`,
                boxShadow: `0 0 12px ${accentHex}99`,
              }}
            />
            {phoneState.assistantName}
          </button>

          <div className="flex items-center gap-2 shrink-0">
            {tab === 'echo' && messages.length > 0 && (
              <button
                type="button"
                onClick={() => setMessages([])}
                className={`p-2 rounded-full transition-colors cursor-pointer ${
                  darkTheme ? 'hover:bg-white/8 text-slate-300' : 'hover:bg-slate-900/6 text-slate-600'
                }`}
                aria-label="Clear conversation"
                title="New conversation"
              >
                <RotateCcw className="w-4 h-4" />
              </button>
            )}

            <button
              type="button"
              onClick={() => setDarkTheme((d) => !d)}
              className={`p-2 rounded-full transition-colors cursor-pointer ${
                darkTheme ? 'hover:bg-white/8 text-slate-300' : 'hover:bg-slate-900/6 text-slate-600'
              }`}
              aria-label={darkTheme ? 'Switch to light mode' : 'Switch to dark mode'}
              title={darkTheme ? 'Light mode' : 'Dark mode'}
            >
              {darkTheme ? <Sun className="w-4 h-4" /> : <Moon className="w-4 h-4" />}
            </button>
          </div>
        </div>
      </header>

      {/* Active Screen */}
      <main className="relative z-10 max-w-3xl mx-auto">
        {tab === 'echo' && (
          <EchoAssistantView
            darkTheme={darkTheme}
            accentHex={accentHex}
            secondaryHex={secondaryHex}
            phoneState={phoneState}
            setPhoneState={setPhoneState}
            messages={messages}
            setMessages={setMessages}
            onRecordHistory={handleRecordHistory}
            queuedCommand={queuedCommand}
            onConsumeQueuedCommand={() => setQueuedCommand(null)}
            onOpenNotesDictation={(seedText) => {
              setPendingDictation({seedText});
              setTab('notes');
            }}
          />
        )}

        {tab === 'notes' && (
          <NotesView
            darkTheme={darkTheme}
            accentHex={accentHex}
            secondaryHex={secondaryHex}
            notes={phoneState.notes}
            onChangeNotes={(notes) => setPhoneState((prev) => ({...prev, notes}))}
            languageTag={phoneState.languageTag}
            autoStartDictation={pendingDictation !== null}
            dictationSeedText={pendingDictation?.seedText}
            onConsumeDictationTrigger={() => setPendingDictation(null)}
          />
        )}

        {tab === 'routines' && (
          <RoutinesView
            darkTheme={darkTheme}
            accentHex={accentHex}
            secondaryHex={secondaryHex}
            routines={phoneState.routines}
            history={history}
            onChangeRoutines={(routines) => setPhoneState((prev) => ({...prev, routines}))}
            onRunRoutine={handleRunRoutine}
            onClearHistory={() => setHistory([])}
          />
        )}

        {tab === 'settings' && (
          <div className="max-w-2xl mx-auto px-4 pt-6 pb-36 space-y-5">
            <div>
              <h1 className="text-2xl sm:text-3xl font-display font-bold tracking-tight">Settings</h1>
              <p className="text-sm opacity-65 mt-1">
                Personalize your voice assistant, look, and background behavior.
              </p>
            </div>

            {/* Appearance: Dark / Light toggle + Colour Wheel */}
            <section className={`rounded-3xl border p-5 sm:p-6 space-y-5 ${cardSurface}`}>
              <div className="flex items-center justify-between gap-4">
                <div className="flex items-center gap-3">
                  <div
                    className="w-9 h-9 rounded-full inline-flex items-center justify-center text-white shrink-0"
                    style={{background: `linear-gradient(135deg, ${accentHex}, ${secondaryHex})`}}
                  >
                    {darkTheme ? <Moon className="w-4 h-4" /> : <Sun className="w-4 h-4" />}
                  </div>
                  <div>
                    <h2 className="text-sm font-semibold">{darkTheme ? 'Dark Mode' : 'Light Mode'}</h2>
                    <p className="text-xs opacity-65">Switch between dark and light themes.</p>
                  </div>
                </div>

                <button
                  type="button"
                  onClick={() => setDarkTheme((d) => !d)}
                  className={`relative w-12 h-7 rounded-full transition-colors cursor-pointer shrink-0 ${
                    darkTheme ? 'bg-slate-700' : 'bg-slate-300'
                  }`}
                  style={darkTheme ? {backgroundColor: accentHex} : undefined}
                  aria-pressed={darkTheme}
                  aria-label="Toggle dark or light mode"
                >
                  <span
                    className={`absolute top-0.5 w-6 h-6 rounded-full bg-white shadow transition-transform ${
                      darkTheme ? 'translate-x-5.5' : 'translate-x-0.5'
                    }`}
                  />
                </button>
              </div>

              <div className="border-t border-inherit pt-5 flex flex-col items-center gap-3">
                <div className="w-full flex items-center justify-between">
                  <p className="text-sm font-semibold">Accent Colour</p>
                  <div className="inline-flex items-center gap-2">
                    <span
                      className="w-4 h-4 rounded-full border border-white/40 shadow-xs"
                      style={{backgroundColor: accentHex}}
                    />
                    <span className="text-xs font-mono opacity-75">{accentHex}</span>
                  </div>
                </div>

                <ColorWheel
                  value={accentHex}
                  onChange={(hex) => setPhoneState((prev) => ({...prev, accentColorHex: hex}))}
                />
              </div>
            </section>

            {/* Owner Voice Lock */}
            <section className={`rounded-3xl border p-5 sm:p-6 space-y-4 ${cardSurface}`}>
              <div className="flex items-center gap-2">
                <Lock className="w-4 h-4" style={{color: accentHex}} />
                <h2 className="text-sm font-semibold">Owner Voice Lock</h2>
              </div>

              <ToggleRow
                title="Respond only to my voice"
                subtitle={
                  phoneState.ownerVoiceEnrolled
                    ? 'Your voiceprint is enrolled locally on this device.'
                    : 'Not enrolled yet. Complete setup on the Echo tab.'
                }
                checked={phoneState.ownerVoiceOnly}
                accentHex={accentHex}
                darkTheme={darkTheme}
                onChange={(v) => setPhoneState((prev) => ({...prev, ownerVoiceOnly: v}))}
              />

              <button
                type="button"
                onClick={() => {
                  setPhoneState((prev) => ({...prev, ownerVoiceEnrolled: false}));
                  setTab('echo');
                }}
                className={`px-4 py-2 rounded-full text-xs font-semibold border transition-colors cursor-pointer ${
                  darkTheme
                    ? 'border-white/15 hover:bg-white/6'
                    : 'border-slate-300 hover:bg-slate-100'
                }`}
              >
                {phoneState.ownerVoiceEnrolled ? 'Re-enroll my voice' : 'Start voice setup'}
              </button>
            </section>

            {/* Background Listening & Quick Panel */}
            <section className={`rounded-3xl border p-5 sm:p-6 space-y-4 ${cardSurface}`}>
              <div className="flex items-center justify-between gap-3">
                <div>
                  <h2 className="text-sm font-semibold">Background & Quick Panel</h2>
                  <p className="text-xs opacity-65 mt-0.5">
                    Toggle Echo ON/OFF anytime from your phone&apos;s quick settings.
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() =>
                    setPhoneState((prev) => ({...prev, wakeWordEnabled: !prev.wakeWordEnabled}))
                  }
                  className="px-3.5 py-2 rounded-2xl text-xs font-semibold inline-flex items-center gap-1.5 transition-all cursor-pointer border shrink-0"
                  style={
                    phoneState.wakeWordEnabled
                      ? {
                          backgroundColor: accentHex,
                          borderColor: accentHex,
                          color: '#FFFFFF',
                        }
                      : {
                          backgroundColor: 'transparent',
                          borderColor: darkTheme ? 'rgba(255,255,255,0.16)' : '#CBD5E1',
                        }
                  }
                >
                  <Power className="w-3.5 h-3.5" />
                  {phoneState.wakeWordEnabled ? 'On' : 'Off'}
                </button>
              </div>

              <div className="border-t border-inherit pt-4 space-y-4">
                <ToggleRow
                  title="Start automatically on boot"
                  subtitle="Keeps Echo listening in the background after restarting your phone."
                  checked={phoneState.startOnBoot}
                  accentHex={accentHex}
                  darkTheme={darkTheme}
                  onChange={(v) => setPhoneState((prev) => ({...prev, startOnBoot: v}))}
                />

                <ToggleRow
                  title="Wave floating bar"
                  subtitle="Quick floating bar for Ask, live Transcribe to Notes, and Song ID."
                  checked={phoneState.nowBarEnabled}
                  accentHex={accentHex}
                  darkTheme={darkTheme}
                  onChange={(v) => setPhoneState((prev) => ({...prev, nowBarEnabled: v}))}
                />

                <ToggleRow
                  title="Battery-friendly listening"
                  subtitle="Reduces background CPU wakeups for all-day battery life."
                  checked={phoneState.batteryFriendlyWake}
                  accentHex={accentHex}
                  darkTheme={darkTheme}
                  onChange={(v) => setPhoneState((prev) => ({...prev, batteryFriendlyWake: v}))}
                />
              </div>
            </section>

            {/* Assistant Identity & Voice */}
            <section className={`rounded-3xl border p-5 sm:p-6 space-y-4 ${cardSurface}`}>
              <h2 className="text-sm font-semibold">Assistant & Voice</h2>

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
                <label className="space-y-1.5 text-xs">
                  <span className="opacity-70 font-medium">Assistant Name</span>
                  <input
                    type="text"
                    value={phoneState.assistantName}
                    onChange={(e) =>
                      setPhoneState((prev) => ({
                        ...prev,
                        assistantName: e.target.value || 'Echo',
                      }))
                    }
                    className={`w-full rounded-xl border px-3.5 py-2.5 text-sm outline-none ${
                      darkTheme
                        ? 'bg-slate-950/70 border-white/10 focus:border-white/25'
                        : 'bg-slate-50 border-slate-200 focus:border-slate-400'
                    }`}
                  />
                </label>

                <label className="space-y-1.5 text-xs">
                  <span className="opacity-70 font-medium">Your Name</span>
                  <input
                    type="text"
                    value={phoneState.userName}
                    onChange={(e) =>
                      setPhoneState((prev) => ({...prev, userName: e.target.value}))
                    }
                    className={`w-full rounded-xl border px-3.5 py-2.5 text-sm outline-none ${
                      darkTheme
                        ? 'bg-slate-950/70 border-white/10 focus:border-white/25'
                        : 'bg-slate-50 border-slate-200 focus:border-slate-400'
                    }`}
                  />
                </label>
              </div>

              <label className="block space-y-1.5 text-xs pt-1">
                <div className="flex justify-between">
                  <span className="opacity-70 font-medium">Speech Speed</span>
                  <span className="font-mono opacity-80">{phoneState.ttsRate.toFixed(2)}x</span>
                </div>
                <input
                  type="range"
                  min={0.6}
                  max={1.6}
                  step={0.05}
                  value={phoneState.ttsRate}
                  onChange={(e) =>
                    setPhoneState((prev) => ({...prev, ttsRate: parseFloat(e.target.value)}))
                  }
                  className="w-full"
                  style={{accentColor: accentHex}}
                />
              </label>

              <div className="border-t border-inherit pt-4 space-y-3">
                <ToggleRow
                  title="Auto-translate commands to English"
                  subtitle="Speak in another language and Echo translates it so commands still work."
                  checked={phoneState.autoTranslateCommands}
                  accentHex={accentHex}
                  darkTheme={darkTheme}
                  onChange={(v) =>
                    setPhoneState((prev) => ({...prev, autoTranslateCommands: v}))
                  }
                />

                <div className="space-y-2">
                  <p className="text-xs opacity-70 font-medium">Speech Language</p>
                  <div className="flex flex-wrap gap-1.5">
                    {SUPPORTED_LANGUAGES.map((lang) => {
                      const selected = phoneState.languageTag === lang.tag;
                      return (
                        <button
                          key={lang.tag}
                          type="button"
                          onClick={() =>
                            setPhoneState((prev) => ({...prev, languageTag: lang.tag}))
                          }
                          className="px-3 py-1.5 rounded-full text-[11px] font-medium border transition-colors cursor-pointer"
                          style={
                            selected
                              ? {
                                  borderColor: accentHex,
                                  backgroundColor: darkTheme
                                    ? `color-mix(in srgb, ${accentHex} 24%, transparent)`
                                    : `color-mix(in srgb, ${accentHex} 14%, transparent)`,
                                  color: accentHex,
                                }
                              : {
                                  borderColor: darkTheme
                                    ? 'rgba(255,255,255,0.12)'
                                    : '#CBD5E1',
                                }
                          }
                        >
                          {lang.label}
                        </button>
                      );
                    })}
                  </div>
                </div>
              </div>
            </section>

            {/* Privacy */}
            <section className={`rounded-3xl border p-5 sm:p-6 ${cardSurface}`}>
              <div className="flex items-start gap-3">
                <Shield className="w-4 h-4 mt-0.5 shrink-0" style={{color: accentHex}} />
                <div className="space-y-1">
                  <h2 className="text-sm font-semibold">Private by Design</h2>
                  <p className="text-xs opacity-65 leading-relaxed">
                    No account required, no ads, and no tracking. Your voiceprint, notes, custom
                    commands, and settings stay locally on your device. Android 9–17 compatible.
                  </p>
                </div>
              </div>
            </section>
          </div>
        )}
      </main>

      {/* Floating Liquid-Glass Bottom Navigation Dock */}
      <div className="fixed inset-x-0 bottom-5 z-40 flex justify-center px-4 pointer-events-none">
        <nav
          aria-label="Primary navigation"
          className={`${glassDockClass} pointer-events-auto flex items-center gap-1 rounded-full p-1.5 max-w-[380px] w-full`}
        >
          {(
            [
              ['echo', 'Echo', Mic],
              ['notes', 'Notes', ListTodo],
              ['routines', 'Commands', Sparkles],
              ['settings', 'Settings', SettingsIcon],
            ] as const
          ).map(([id, label, Icon]) => {
            const active = tab === id;
            return (
              <button
                key={id}
                type="button"
                onClick={() => setTab(id)}
                className="flex-1 min-w-0 flex flex-col items-center justify-center gap-1 py-2 px-2 rounded-full transition-all duration-200 cursor-pointer"
                style={
                  active
                    ? {
                        backgroundColor: darkTheme
                          ? `color-mix(in srgb, ${accentHex} 26%, transparent)`
                          : `color-mix(in srgb, ${accentHex} 14%, transparent)`,
                        color: accentHex,
                      }
                    : undefined
                }
              >
                <Icon className={`w-[18px] h-[18px] ${active ? '' : 'opacity-60'}`} />
                <span
                  className={`text-[10.5px] leading-none tracking-tight truncate max-w-full ${
                    active ? 'font-semibold' : 'opacity-60 font-medium'
                  }`}
                >
                  {label}
                </span>
              </button>
            );
          })}
        </nav>
      </div>
    </div>
  );
}

interface ToggleRowProps {
  title: string;
  subtitle: string;
  checked: boolean;
  accentHex: string;
  darkTheme: boolean;
  onChange: (next: boolean) => void;
}

const ToggleRow: React.FC<ToggleRowProps> = ({
  title,
  subtitle,
  checked,
  accentHex,
  darkTheme,
  onChange,
}) => (
  <div className="flex items-center justify-between gap-4">
    <div className="min-w-0">
      <p className="text-sm font-medium">{title}</p>
      <p className="text-xs opacity-65 leading-relaxed">{subtitle}</p>
    </div>
    <button
      type="button"
      onClick={() => onChange(!checked)}
      className={`relative w-12 h-7 rounded-full shrink-0 transition-colors cursor-pointer ${
        darkTheme ? 'bg-slate-700' : 'bg-slate-300'
      }`}
      style={checked ? {backgroundColor: accentHex} : undefined}
      aria-pressed={checked}
      aria-label={title}
    >
      <span
        className={`absolute top-0.5 w-6 h-6 rounded-full bg-white shadow transition-transform ${
          checked ? 'translate-x-5.5' : 'translate-x-0.5'
        }`}
      />
    </button>
  </div>
);
