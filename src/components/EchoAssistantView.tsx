import React, {useEffect, useRef, useState} from 'react';
import {
  Check,
  FileText,
  Lock,
  Mic,
  Music,
  Pause,
  Play,
  Send,
  Square,
  Undo2,
} from 'lucide-react';
import {
  PendingConfirmation,
  PendingFollowUp,
  runEchoCommand,
  SimHistoryEntry,
  SimPhoneState,
  SimRichCard,
  SimUndoAction,
  VoiceState,
} from '../engine/echoSimulatorEngine';
import {EchoOrbCanvas} from './EchoOrbCanvas';

export interface ChatMessage {
  id: string;
  isUser: boolean;
  text: string;
  richCard?: SimRichCard;
  undo?: SimUndoAction;
  detectedTranslation?: string;
}

interface EchoAssistantViewProps {
  darkTheme: boolean;
  accentHex: string;
  secondaryHex: string;
  phoneState: SimPhoneState;
  setPhoneState: React.Dispatch<React.SetStateAction<SimPhoneState>>;
  messages: ChatMessage[];
  setMessages: React.Dispatch<React.SetStateAction<ChatMessage[]>>;
  onRecordHistory: (entry: SimHistoryEntry) => void;
  queuedCommand: string | null;
  onConsumeQueuedCommand: () => void;
  onOpenNotesDictation: (seedText?: string) => void;
}

const SUGGESTIONS = [
  'Call Mom',
  'Open notes and start dictating',
  'Open Spotify and play jazz',
  'Set a timer for 2 minutes',
  "What's the weather in Tokyo?",
];

function formatTimer(secs: number): string {
  const m = Math.floor(secs / 60);
  const s = secs % 60;
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`;
}

export const EchoAssistantView: React.FC<EchoAssistantViewProps> = ({
  darkTheme,
  accentHex,
  secondaryHex,
  phoneState,
  setPhoneState,
  messages,
  setMessages,
  onRecordHistory,
  queuedCommand,
  onConsumeQueuedCommand,
  onOpenNotesDictation,
}) => {
  const [voiceState, setVoiceState] = useState<VoiceState>('idle');
  const [audioLevel, setAudioLevel] = useState(0);
  const [partialText, setPartialText] = useState('');
  const [typedInput, setTypedInput] = useState('');
  const [pendingConf, setPendingConf] = useState<PendingConfirmation | null>(null);
  const [pendingFollowUp, setPendingFollowUp] = useState<PendingFollowUp | null>(null);

  // First-run Owner Voice Lock setup state
  const [showEnrollment, setShowEnrollment] = useState(!phoneState.ownerVoiceEnrolled);
  const [samplesCaptured, setSamplesCaptured] = useState(0);
  const [isRecordingSample, setIsRecordingSample] = useState(false);
  const [enrollNote, setEnrollNote] = useState(
    `Say "Hey ${phoneState.assistantName}" 3 times so commands respond only to your voice.`
  );

  const feedEndRef = useRef<HTMLDivElement | null>(null);
  const recognitionRef = useRef<unknown>(null);

  useEffect(() => {
    if (!phoneState.ownerVoiceEnrolled) {
      setShowEnrollment(true);
      setSamplesCaptured(0);
      setEnrollNote(
        `Say "Hey ${phoneState.assistantName}" 3 times so commands respond only to your voice.`
      );
    } else {
      setShowEnrollment(false);
    }
  }, [phoneState.ownerVoiceEnrolled, phoneState.assistantName]);

  // Live timer tick
  useEffect(() => {
    const id = window.setInterval(() => {
      setMessages((prev) => {
        const hasRunning = prev.some(
          (m) => m.richCard?.type === 'timer' && m.richCard.running && m.richCard.remainingSeconds > 0
        );
        if (!hasRunning) return prev;
        return prev.map((m) => {
          if (m.richCard?.type === 'timer' && m.richCard.running && m.richCard.remainingSeconds > 0) {
            const next = m.richCard.remainingSeconds - 1;
            return {
              ...m,
              richCard: {...m.richCard, remainingSeconds: next, running: next > 0},
            };
          }
          return m;
        });
      });
    }, 1000);
    return () => window.clearInterval(id);
  }, [setMessages]);

  useEffect(() => {
    if (messages.length > 0 || pendingConf) {
      feedEndRef.current?.scrollIntoView({behavior: 'smooth', block: 'end'});
    }
  }, [messages.length, pendingConf]);

  // Simulated audio pulse while listening
  useEffect(() => {
    if (voiceState !== 'listening') {
      setAudioLevel(0);
      return;
    }
    const id = window.setInterval(() => {
      setAudioLevel(0.25 + Math.random() * 0.65);
    }, 140);
    return () => window.clearInterval(id);
  }, [voiceState]);

  const speak = (text: string) => {
    if (typeof window === 'undefined' || !('speechSynthesis' in window)) {
      setVoiceState('idle');
      return;
    }
    try {
      window.speechSynthesis.cancel();
      const utter = new SpeechSynthesisUtterance(text);
      utter.rate = phoneState.ttsRate;
      utter.onstart = () => setVoiceState('speaking');
      utter.onend = () => setVoiceState('idle');
      utter.onerror = () => setVoiceState('idle');
      window.speechSynthesis.speak(utter);
    } catch {
      setVoiceState('idle');
    }
  };

  const handleCommand = async (raw: string) => {
    const trimmed = raw.trim();
    if (!trimmed) return;

    const cleaned =
      trimmed.replace(new RegExp(`^hey\\s+${phoneState.assistantName}[,\\s]*`, 'i'), '').trim() ||
      trimmed;
    setMessages((prev) => [...prev, {id: `u_${Date.now()}`, isUser: true, text: trimmed}]);
    setVoiceState('thinking');
    setPartialText('');

    const out = await runEchoCommand(cleaned, phoneState, pendingConf, pendingFollowUp);
    setPhoneState(out.nextState);
    setPendingConf(out.pendingConfirmation || null);
    setPendingFollowUp(out.pendingFollowUp || null);

    setMessages((prev) => [
      ...prev,
      {
        id: `a_${Date.now()}_${Math.random()}`,
        isUser: false,
        text: out.displayText,
        richCard: out.richCard,
        undo: out.undo,
        detectedTranslation: out.detectedTranslation,
      },
    ]);
    onRecordHistory({
      id: `h_${Date.now()}`,
      commandText: trimmed,
      responseText: out.spokenText,
      timestamp: Date.now(),
    });
    speak(out.spokenText);
    if (out.openNotesDictation) {
      window.setTimeout(() => {
        onOpenNotesDictation(out.dictationSeedText);
      }, 350);
    }
  };

  // Run routine triggered from Routines tab
  useEffect(() => {
    if (!queuedCommand) return;
    const cmd = queuedCommand;
    onConsumeQueuedCommand();
    void handleCommand(cmd);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [queuedCommand]);

  const toggleMic = () => {
    if (voiceState === 'listening') {
      try {
        (recognitionRef.current as {stop?: () => void} | null)?.stop?.();
      } catch {
        // ignore
      }
      setVoiceState('idle');
      return;
    }

    const SpeechRecognitionCtor =
      (
        window as unknown as {
          SpeechRecognition?: new () => unknown;
          webkitSpeechRecognition?: new () => unknown;
        }
      ).SpeechRecognition ||
      (window as unknown as {webkitSpeechRecognition?: new () => unknown}).webkitSpeechRecognition;

    if (!SpeechRecognitionCtor) {
      setVoiceState('listening');
      setPartialText(`"Hey ${phoneState.assistantName}, what's the weather today?"`);
      window.setTimeout(() => {
        void handleCommand("What's the weather today?");
      }, 1100);
      return;
    }

    try {
      const rec = new SpeechRecognitionCtor() as {
        lang: string;
        interimResults: boolean;
        onresult: (e: {results: ArrayLike<ArrayLike<{transcript: string}>>}) => void;
        onend: () => void;
        onerror: () => void;
        start: () => void;
        stop: () => void;
      };
      rec.lang = phoneState.languageTag || 'en-US';
      rec.interimResults = true;
      let latest = '';
      rec.onresult = (e) => {
        const res = Array.from(e.results)
          .map((r) => r[0].transcript)
          .join(' ');
        latest = res;
        setPartialText(res);
      };
      rec.onend = () => {
        if (latest.trim()) void handleCommand(latest);
        else setVoiceState('idle');
      };
      rec.onerror = () => setVoiceState('idle');
      recognitionRef.current = rec;
      setVoiceState('listening');
      setPartialText('');
      rec.start();
    } catch {
      setVoiceState('idle');
    }
  };

  const captureVoiceSample = () => {
    if (isRecordingSample) return;
    setIsRecordingSample(true);
    setEnrollNote(`Listening… say "Hey ${phoneState.assistantName}"`);
    window.setTimeout(() => {
      const nextCount = samplesCaptured + 1;
      setSamplesCaptured(nextCount);
      setIsRecordingSample(false);
      if (nextCount >= 3) {
        setPhoneState((prev) => ({...prev, ownerVoiceEnrolled: true, ownerVoiceOnly: true}));
        setEnrollNote(`Voice locked! Only your voice can trigger ${phoneState.assistantName}.`);
        window.setTimeout(() => {
          setShowEnrollment(false);
        }, 700);
      } else {
        setEnrollNote(`Captured ${nextCount} of 3 samples. Tap again to continue.`);
      }
    }, 900);
  };

  const toggleTimerCard = (timerId: string) => {
    setMessages((prev) =>
      prev.map((m) =>
        m.richCard?.type === 'timer' && m.richCard.id === timerId
          ? {...m, richCard: {...m.richCard, running: !m.richCard.running}}
          : m
      )
    );
  };

  const activeTimer = messages
    .map((m) => m.richCard)
    .find(
      (c): c is Extract<SimRichCard, {type: 'timer'}> =>
        c?.type === 'timer' && c.running && c.remainingSeconds > 0
    );

  const glassClass = darkTheme ? 'liquid-glass-dark' : 'liquid-glass-light';
  const cardSurface = darkTheme
    ? 'bg-slate-900/75 border-white/8'
    : 'bg-white border-slate-200 shadow-xs';

  return (
    <div className="max-w-2xl mx-auto px-4 pt-5 pb-32 flex flex-col min-h-[calc(100dvh-68px)] relative">
      {/* First-run Owner Voice Lock setup card */}
      {showEnrollment && (
        <section
          className={`mb-6 rounded-3xl p-5 sm:p-6 border backdrop-blur-sm transition-colors ${cardSurface}`}
        >
          <div className="flex items-start justify-between gap-4">
            <div className="space-y-1.5">
              <div
                className="inline-flex items-center gap-1.5 text-[11px] font-semibold uppercase tracking-wider"
                style={{color: accentHex}}
              >
                <Lock className="w-3.5 h-3.5" />
                Owner Voice Lock
              </div>
              <h2 className="text-lg sm:text-xl font-display font-bold leading-snug">
                Train {phoneState.assistantName} to recognize your voice
              </h2>
              <p className="text-sm opacity-70 leading-relaxed">{enrollNote}</p>
            </div>
            <button
              type="button"
              onClick={() => setShowEnrollment(false)}
              className="text-xs font-medium opacity-55 hover:opacity-100 cursor-pointer whitespace-nowrap pt-0.5"
            >
              Skip
            </button>
          </div>

          <div className="mt-5 flex flex-wrap items-center justify-between gap-4">
            <div className="flex items-center gap-2">
              {[0, 1, 2].map((i) => (
                <span
                  key={i}
                  className="w-2.5 h-2.5 rounded-full transition-all"
                  style={{
                    backgroundColor:
                      i < samplesCaptured ? accentHex : darkTheme ? '#334155' : '#CBD5E1',
                    transform: i < samplesCaptured ? 'scale(1.18)' : 'scale(1)',
                  }}
                />
              ))}
              <span className="text-xs font-mono opacity-60 ml-1">{samplesCaptured}/3</span>
            </div>

            <button
              type="button"
              onClick={captureVoiceSample}
              disabled={isRecordingSample || samplesCaptured >= 3}
              className="px-5 py-2.5 rounded-full text-xs font-semibold text-white inline-flex items-center gap-2 transition-transform active:scale-95 cursor-pointer disabled:opacity-65"
              style={{background: `linear-gradient(135deg, ${accentHex}, ${secondaryHex})`}}
            >
              {samplesCaptured >= 3 ? (
                <>
                  <Check className="w-4 h-4" />
                  Voice Locked
                </>
              ) : (
                <>
                  <Mic className="w-4 h-4" />
                  {isRecordingSample ? 'Listening…' : `Record sample ${samplesCaptured + 1}`}
                </>
              )}
            </button>
          </div>
        </section>
      )}

      {/* Centered Siri-like Orb */}
      <div
        className={`flex flex-col items-center justify-center transition-all ${
          messages.length === 0 ? 'flex-1 py-6 sm:py-10' : 'py-2'
        }`}
      >
        <div className="relative flex items-center justify-center">
          <div
            aria-hidden="true"
            className="absolute rounded-full blur-3xl opacity-25 pointer-events-none transition-all duration-700"
            style={{
              width: messages.length === 0 ? 280 : 160,
              height: messages.length === 0 ? 280 : 160,
              background: `radial-gradient(circle, ${accentHex} 0%, ${secondaryHex} 60%, transparent 100%)`,
            }}
          />
          <EchoOrbCanvas
            voiceState={voiceState}
            audioLevel={audioLevel}
            accentHex={accentHex}
            secondaryHex={secondaryHex}
            size={messages.length === 0 ? 196 : 112}
            onClick={toggleMic}
          />
        </div>

        <p className="mt-3 text-sm font-medium opacity-75 text-center max-w-md">
          {voiceState === 'listening'
            ? partialText || 'Listening…'
            : voiceState === 'thinking'
            ? 'Thinking…'
            : voiceState === 'speaking'
            ? 'Speaking…'
            : phoneState.wakeWordEnabled
            ? `Tap the orb or say "Hey ${phoneState.assistantName}"`
            : 'Background listening paused · Tap the orb to speak'}
        </p>

        {messages.length === 0 && (
          <div className="mt-7 flex flex-wrap justify-center gap-2 max-w-lg">
            {SUGGESTIONS.map((s) => (
              <button
                key={s}
                type="button"
                onClick={() => void handleCommand(s)}
                className={`px-3.5 py-2 rounded-full text-xs font-medium border transition-colors cursor-pointer ${
                  darkTheme
                    ? 'bg-slate-900/55 border-white/10 hover:border-white/25 text-slate-200'
                    : 'bg-white/90 border-slate-200 hover:border-slate-400 text-slate-700 shadow-2xs'
                }`}
              >
                {s}
              </button>
            ))}
          </div>
        )}
      </div>

      {/* Conversation feed */}
      {messages.length > 0 && (
        <div className="flex-1 space-y-4 mt-4 mb-5">
          {messages.map((msg) => (
            <div key={msg.id} className={`flex flex-col ${msg.isUser ? 'items-end' : 'items-start'}`}>
              <div
                className={`max-w-[85%] rounded-2xl px-4 py-2.5 text-sm leading-relaxed ${
                  msg.isUser
                    ? 'text-white rounded-br-sm'
                    : darkTheme
                    ? 'bg-slate-900/85 border border-white/8 text-slate-100 rounded-bl-sm'
                    : 'bg-white border border-slate-200 text-slate-900 rounded-bl-sm shadow-xs'
                }`}
                style={msg.isUser ? {backgroundColor: accentHex} : undefined}
              >
                {msg.text}
                {msg.detectedTranslation && (
                  <p className="mt-1 text-[11px] opacity-65 italic">
                    Translated to English: &ldquo;{msg.detectedTranslation}&rdquo;
                  </p>
                )}
                {msg.undo && (
                  <button
                    type="button"
                    onClick={() => {
                      const res = msg.undo!.run(phoneState);
                      setPhoneState(res.nextState);
                      setMessages((prev) => [
                        ...prev,
                        {id: `undo_${Date.now()}`, isUser: false, text: res.message},
                      ]);
                    }}
                    className="mt-2 flex items-center gap-1 text-xs font-semibold opacity-85 hover:opacity-100 cursor-pointer"
                    style={{color: secondaryHex}}
                  >
                    <Undo2 className="w-3.5 h-3.5" />
                    {msg.undo.label}
                  </button>
                )}
              </div>

              {msg.richCard?.type === 'weather' && (
                <div className={`mt-2 w-full max-w-xs rounded-2xl p-4 border ${cardSurface}`}>
                  <p className="text-xs font-medium opacity-65">{msg.richCard.location}</p>
                  <div className="flex items-baseline justify-between mt-1">
                    <span className="text-3xl font-display font-bold">{msg.richCard.tempC}°C</span>
                    <span className="text-xs font-medium" style={{color: secondaryHex}}>
                      {msg.richCard.condition}
                    </span>
                  </div>
                  <p className="text-xs opacity-65 mt-1">
                    H {msg.richCard.highC}° · L {msg.richCard.lowC}° · Rain {msg.richCard.rainProb}%
                  </p>
                </div>
              )}

              {msg.richCard?.type === 'timer' && (
                <div
                  className={`mt-2 w-full max-w-xs rounded-2xl p-4 border flex items-center justify-between ${cardSurface}`}
                >
                  <div>
                    <p className="text-xs opacity-65">{msg.richCard.label}</p>
                    <p className="text-2xl font-mono font-bold tabular-nums">
                      {formatTimer(msg.richCard.remainingSeconds)}
                    </p>
                  </div>
                  <button
                    type="button"
                    onClick={() => {
                      if (msg.richCard?.type === 'timer') toggleTimerCard(msg.richCard.id);
                    }}
                    className="w-10 h-10 rounded-full text-white inline-flex items-center justify-center cursor-pointer"
                    style={{backgroundColor: accentHex}}
                    aria-label={msg.richCard.running ? 'Pause timer' : 'Resume timer'}
                  >
                    {msg.richCard.running ? (
                      <Pause className="w-4 h-4" />
                    ) : (
                      <Play className="w-4 h-4 ml-0.5" />
                    )}
                  </button>
                </div>
              )}

              {msg.richCard?.type === 'contact' && (
                <div className={`mt-2 w-full max-w-xs rounded-2xl p-3.5 border ${cardSurface}`}>
                  <p className="text-sm font-semibold">{msg.richCard.name}</p>
                  <p className="text-xs font-mono opacity-65">{msg.richCard.phone}</p>
                </div>
              )}

              {msg.richCard?.type === 'notelist' && (
                <div className={`mt-2 w-full max-w-xs rounded-2xl p-4 border ${cardSurface}`}>
                  <p className="text-sm font-semibold mb-1.5">{msg.richCard.title}</p>
                  <ul className="space-y-1 text-xs opacity-80">
                    {msg.richCard.items.length === 0 ? (
                      <li>Empty list</li>
                    ) : (
                      msg.richCard.items.map((item, i) => <li key={i}>• {item}</li>)
                    )}
                  </ul>
                </div>
              )}

              {msg.richCard?.type === 'map' && (
                <div className={`mt-2 w-full max-w-xs rounded-2xl p-3.5 border ${cardSurface}`}>
                  <p className="text-sm font-semibold">{msg.richCard.title}</p>
                  <p className="text-xs opacity-65 mt-0.5">{msg.richCard.subtitle}</p>
                </div>
              )}

              {msg.richCard?.type === 'web' && (
                <a
                  href={msg.richCard.url}
                  target="_blank"
                  rel="noreferrer"
                  className={`mt-2 block w-full max-w-xs rounded-2xl p-3.5 border transition-colors hover:opacity-90 ${cardSurface}`}
                >
                  <p className="text-sm font-semibold">{msg.richCard.title}</p>
                  <p className="text-xs opacity-70 mt-1 line-clamp-3">{msg.richCard.snippet}</p>
                </a>
              )}
            </div>
          ))}
          <div ref={feedEndRef} />
        </div>
      )}

      {/* Confirmation prompt */}
      {pendingConf && (
        <div className={`mb-4 rounded-2xl p-4 border ${cardSurface}`}>
          <p className="text-sm font-semibold">{pendingConf.title}</p>
          <p className="text-xs opacity-75 mt-0.5">{pendingConf.message}</p>
          <div className="mt-3 flex gap-2">
            <button
              type="button"
              onClick={() => void handleCommand('yes')}
              className="px-4 py-1.5 rounded-full text-xs font-semibold text-white cursor-pointer"
              style={{backgroundColor: accentHex}}
            >
              {pendingConf.confirmLabel}
            </button>
            <button
              type="button"
              onClick={() => void handleCommand('cancel')}
              className={`px-4 py-1.5 rounded-full text-xs font-medium border cursor-pointer ${
                darkTheme ? 'border-white/15 text-slate-200' : 'border-slate-300 text-slate-700'
              }`}
            >
              Cancel
            </button>
          </div>
        </div>
      )}

      {/* Wave Floating Pill (Ask, Transcribe to Notes, Song ID) */}
      {phoneState.nowBarEnabled && (
        <div className="mb-3.5 flex justify-center">
          <div className={`${glassClass} rounded-full px-3 py-1.5 inline-flex items-center gap-2 max-w-full`}>
            <button
              type="button"
              onClick={toggleMic}
              className="w-7 h-7 rounded-full text-white inline-flex items-center justify-center shrink-0 cursor-pointer transition-transform active:scale-95"
              style={{background: `linear-gradient(135deg, ${accentHex}, ${secondaryHex})`}}
              aria-label="Ask Echo from Wave"
            >
              <Mic className="w-3.5 h-3.5" />
            </button>

            <span className="text-xs font-semibold whitespace-nowrap pr-0.5">
              {activeTimer ? (
                <span className="font-mono tabular-nums">
                  {formatTimer(activeTimer.remainingSeconds)}
                </span>
              ) : (
                'Wave'
              )}
            </span>

            <div className={`h-3.5 w-px shrink-0 ${darkTheme ? 'bg-white/15' : 'bg-slate-900/15'}`} />

            <button
              type="button"
              onClick={() => onOpenNotesDictation()}
              className="px-2 py-1 rounded-full text-[11px] font-medium inline-flex items-center gap-1 opacity-85 hover:opacity-100 cursor-pointer whitespace-nowrap"
              aria-label="Transcribe to Notes with Wave"
            >
              <FileText className="w-3.5 h-3.5" />
              Transcribe
            </button>

            <button
              type="button"
              onClick={() => void handleCommand('What song is playing?')}
              className="px-2 py-1 rounded-full text-[11px] font-medium inline-flex items-center gap-1 opacity-85 hover:opacity-100 cursor-pointer whitespace-nowrap"
              aria-label="Identify playing song with Wave"
            >
              <Music className="w-3.5 h-3.5" />
              Song ID
            </button>
          </div>
        </div>
      )}

      {/* Command Input Bar */}
      <form
        onSubmit={(e) => {
          e.preventDefault();
          if (typedInput.trim()) {
            void handleCommand(typedInput);
            setTypedInput('');
          }
        }}
        className="flex items-center gap-2.5 mt-auto"
      >
        <div
          className={`flex-1 flex items-center rounded-full border px-4 py-2.5 transition-colors ${
            darkTheme
              ? 'bg-slate-900/80 border-white/10 focus-within:border-white/25'
              : 'bg-white border-slate-200 focus-within:border-slate-400 shadow-xs'
          }`}
        >
          <input
            type="text"
            value={typedInput}
            onChange={(e) => setTypedInput(e.target.value)}
            placeholder={`Ask ${phoneState.assistantName} anything…`}
            className="flex-1 bg-transparent text-sm outline-none placeholder:opacity-45"
          />
          {typedInput.trim() && (
            <button
              type="submit"
              className="p-1 cursor-pointer"
              style={{color: accentHex}}
              aria-label="Send command"
            >
              <Send className="w-4 h-4" />
            </button>
          )}
        </div>

        <button
          type="button"
          onClick={toggleMic}
          className="w-11 h-11 rounded-full text-white inline-flex items-center justify-center shrink-0 transition-transform active:scale-95 cursor-pointer shadow-lg"
          style={{background: `linear-gradient(135deg, ${accentHex}, ${secondaryHex})`}}
          aria-label={voiceState === 'listening' ? 'Stop listening' : 'Speak command'}
        >
          {voiceState === 'listening' ? <Square className="w-4 h-4" /> : <Mic className="w-5 h-5" />}
        </button>
      </form>
    </div>
  );
};
