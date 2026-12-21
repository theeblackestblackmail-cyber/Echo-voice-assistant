import React, {useCallback, useEffect, useRef, useState} from 'react';
import {
  Check,
  CheckSquare,
  Copy,
  Mic,
  Plus,
  Share2,
  Square,
  Trash2,
} from 'lucide-react';
import {SimNote} from '../engine/echoSimulatorEngine';

interface NotesViewProps {
  darkTheme: boolean;
  accentHex: string;
  secondaryHex: string;
  notes: SimNote[];
  onChangeNotes: (next: SimNote[]) => void;
  languageTag?: string;
  autoStartDictation?: boolean;
  dictationSeedText?: string;
  onConsumeDictationTrigger?: () => void;
}

interface SpeechRecLike {
  lang: string;
  continuous: boolean;
  interimResults: boolean;
  onresult: (e: {
    resultIndex: number;
    results: ArrayLike<{isFinal: boolean; 0: {transcript: string}}>;
  }) => void;
  onend: () => void;
  onerror: () => void;
  start: () => void;
  stop: () => void;
}

export const NotesView: React.FC<NotesViewProps> = ({
  darkTheme,
  accentHex,
  secondaryHex,
  notes,
  onChangeNotes,
  languageTag = 'en-US',
  autoStartDictation = false,
  dictationSeedText,
  onConsumeDictationTrigger,
}) => {
  const [creating, setCreating] = useState(false);
  const [title, setTitle] = useState('');
  const [body, setBody] = useState('');
  const [isChecklist, setIsChecklist] = useState(true);
  const [checkedMap, setCheckedMap] = useState<Record<string, boolean>>({});
  const [quickAdd, setQuickAdd] = useState<Record<string, string>>({});

  // Live Voice Dictation state (Claude-style composer)
  const [isDictating, setIsDictating] = useState(false);
  const [dictationText, setDictationText] = useState('');
  const [dictationPartial, setDictationPartial] = useState('');
  const [dictationNotice, setDictationNotice] = useState<string | null>(null);
  const [copiedId, setCopiedId] = useState<string | null>(null);

  const recRef = useRef<SpeechRecLike | null>(null);
  const wantDictationRef = useRef(false);

  const cardSurface = darkTheme
    ? 'bg-slate-900/65 border-white/8'
    : 'bg-white border-slate-200/90 shadow-xs';

  const stopDictation = useCallback(() => {
    wantDictationRef.current = false;
    setIsDictating(false);
    setDictationPartial('');
    try {
      recRef.current?.stop();
    } catch {
      // ignore
    }
    recRef.current = null;
  }, []);

  const startDictation = useCallback(() => {
    const SpeechRecognitionCtor =
      (
        window as unknown as {
          SpeechRecognition?: new () => SpeechRecLike;
          webkitSpeechRecognition?: new () => SpeechRecLike;
        }
      ).SpeechRecognition ||
      (window as unknown as {webkitSpeechRecognition?: new () => SpeechRecLike})
        .webkitSpeechRecognition;

    if (!SpeechRecognitionCtor) {
      setDictationNotice(
        'Live microphone dictation uses your browser speech engine (or on-device Android speech in the APK). You can still type or paste below.'
      );
      return;
    }

    setDictationNotice(null);
    wantDictationRef.current = true;
    setIsDictating(true);

    const launch = () => {
      if (!wantDictationRef.current) return;
      try {
        const rec = new SpeechRecognitionCtor();
        rec.lang = languageTag || 'en-US';
        rec.continuous = true;
        rec.interimResults = true;
        rec.onresult = (e) => {
          let interim = '';
          let finalChunk = '';
          for (let i = e.resultIndex; i < e.results.length; i++) {
            const res = e.results[i];
            const transcript = res[0]?.transcript || '';
            if (res.isFinal) finalChunk += transcript + ' ';
            else interim += transcript;
          }
          if (finalChunk.trim()) {
            setDictationText((prev) =>
              (prev.trimEnd() ? prev.trimEnd() + ' ' : '') + finalChunk.trim()
            );
          }
          setDictationPartial(interim.trim());
        };
        rec.onerror = () => {
          wantDictationRef.current = false;
          setIsDictating(false);
          setDictationPartial('');
        };
        rec.onend = () => {
          setDictationPartial('');
          if (wantDictationRef.current) {
            window.setTimeout(launch, 120);
          } else {
            setIsDictating(false);
          }
        };
        recRef.current = rec;
        rec.start();
      } catch {
        wantDictationRef.current = false;
        setIsDictating(false);
      }
    };

    launch();
  }, [languageTag]);

  useEffect(() => {
    if (!autoStartDictation) return;
    if (dictationSeedText) {
      setDictationText((prev) =>
        prev.trim() ? `${prev.trim()} ${dictationSeedText}` : dictationSeedText
      );
    }
    onConsumeDictationTrigger?.();
    startDictation();
  }, [autoStartDictation, dictationSeedText, onConsumeDictationTrigger, startDictation]);

  useEffect(() => {
    return () => {
      wantDictationRef.current = false;
      try {
        recRef.current?.stop();
      } catch {
        // ignore
      }
    };
  }, []);

  const flashCopied = (id: string) => {
    setCopiedId(id);
    window.setTimeout(() => {
      setCopiedId((cur) => (cur === id ? null : cur));
    }, 1500);
  };

  const copyText = async (text: string, id: string) => {
    const clean = text.trim();
    if (!clean) return;
    try {
      await navigator.clipboard.writeText(clean);
      flashCopied(id);
    } catch {
      setDictationNotice('Select the text and copy it manually.');
    }
  };

  const shareText = async (text: string) => {
    const clean = text.trim();
    if (!clean) return;
    if (navigator.share) {
      try {
        await navigator.share({text: clean});
        return;
      } catch {
        // user cancelled or unavailable
      }
    }
    await copyText(clean, 'dictation');
  };

  const saveDictationAsNote = () => {
    const clean = [dictationText.trim(), dictationPartial.trim()].filter(Boolean).join(' ').trim();
    if (!clean) return;
    const words = clean.split(/\s+/).slice(0, 5).join(' ');
    const noteTitle = words.length > 0 ? words : 'Voice Note';
    const nextNote: SimNote = {
      id: `note_${Date.now()}`,
      title: noteTitle,
      items: [clean],
      isChecklist: false,
    };
    onChangeNotes([nextNote, ...notes]);
    stopDictation();
    setDictationText('');
    setDictationPartial('');
  };

  const handleSave = (e: React.FormEvent) => {
    e.preventDefault();
    const cleanTitle = title.trim();
    if (!cleanTitle) return;
    const items = isChecklist
      ? body
          .split('\n')
          .map((l) => l.trim())
          .filter(Boolean)
      : body.trim()
      ? [body.trim()]
      : [];
    const nextNote: SimNote = {
      id: `note_${Date.now()}`,
      title: cleanTitle,
      items,
      isChecklist,
    };
    onChangeNotes([nextNote, ...notes]);
    setTitle('');
    setBody('');
    setCreating(false);
  };

  const toggleItem = (noteId: string, idx: number) => {
    const key = `${noteId}_${idx}`;
    setCheckedMap((prev) => ({...prev, [key]: !prev[key]}));
  };

  const addItem = (noteId: string) => {
    const value = (quickAdd[noteId] || '').trim();
    if (!value) return;
    onChangeNotes(
      notes.map((n) => (n.id === noteId ? {...n, items: [...n.items, value]} : n))
    );
    setQuickAdd((prev) => ({...prev, [noteId]: ''}));
  };

  const deleteNote = (noteId: string) => {
    onChangeNotes(notes.filter((n) => n.id !== noteId));
  };

  const fullDictationValue =
    dictationPartial.trim().length > 0
      ? `${dictationText.trim()}${dictationText.trim() ? ' ' : ''}${dictationPartial.trim()}`
      : dictationText;

  return (
    <div className="max-w-2xl mx-auto px-4 pt-6 pb-36 space-y-5">
      <div className="flex items-start justify-between gap-4">
        <div className="min-w-0">
          <h1 className="text-2xl sm:text-3xl font-display font-bold tracking-tight">
            Notes & Lists
          </h1>
          <p className="text-sm opacity-65 mt-1">
            Speak hands-free to dictate ideas, then copy, share, or save.
          </p>
        </div>

        <button
          type="button"
          onClick={() => setCreating((v) => !v)}
          className="px-4 py-2 rounded-full text-xs font-semibold text-white inline-flex items-center gap-1.5 shrink-0 cursor-pointer transition-transform active:scale-95"
          style={{background: `linear-gradient(135deg, ${accentHex}, ${secondaryHex})`}}
        >
          <Plus className="w-4 h-4" />
          New
        </button>
      </div>

      {/* Claude-style Live Voice Dictation Composer */}
      <section className={`rounded-3xl border p-5 space-y-3.5 ${cardSurface}`}>
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="min-w-0 flex-1">
            <h2 className="text-base font-display font-semibold">Voice Dictation</h2>
            <p className="text-xs opacity-65 mt-0.5">
              {isDictating
                ? 'Listening continuously — pause anytime, your text keeps growing.'
                : 'Tap Dictate or say "Open notes and start dictating".'}
            </p>
          </div>
          <button
            type="button"
            onClick={() => (isDictating ? stopDictation() : startDictation())}
            className="px-4 py-2 rounded-full text-xs font-semibold text-white inline-flex items-center gap-1.5 shrink-0 cursor-pointer transition-transform active:scale-95"
            style={{
              background: isDictating
                ? '#EF4444'
                : `linear-gradient(135deg, ${accentHex}, ${secondaryHex})`,
            }}
          >
            {isDictating ? (
              <>
                <Square className="w-3.5 h-3.5 fill-current" />
                Stop
              </>
            ) : (
              <>
                <Mic className="w-3.5 h-3.5" />
                Dictate
              </>
            )}
          </button>
        </div>

        <textarea
          value={fullDictationValue}
          onChange={(e) => {
            setDictationPartial('');
            setDictationText(e.target.value);
          }}
          rows={4}
          placeholder="Your spoken idea appears here live… ready to copy as a prompt, message, or note."
          className={`w-full rounded-2xl border px-3.5 py-3 text-sm leading-relaxed outline-none resize-y ${
            darkTheme
              ? 'bg-slate-950/70 border-white/10 focus:border-white/25'
              : 'bg-slate-50 border-slate-200 focus:border-slate-400'
          }`}
        />

        {dictationNotice && (
          <p className="text-xs opacity-70 leading-relaxed">{dictationNotice}</p>
        )}

        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            disabled={!fullDictationValue.trim()}
            onClick={() => void copyText(fullDictationValue, 'dictation')}
            className={`px-3.5 py-1.5 rounded-full text-xs font-medium border inline-flex items-center gap-1.5 cursor-pointer disabled:opacity-40 disabled:cursor-not-allowed ${
              darkTheme
                ? 'border-white/15 hover:bg-white/6'
                : 'border-slate-300 hover:bg-slate-100'
            }`}
          >
            {copiedId === 'dictation' ? (
              <>
                <Check className="w-3.5 h-3.5" style={{color: accentHex}} />
                Copied
              </>
            ) : (
              <>
                <Copy className="w-3.5 h-3.5" />
                Copy
              </>
            )}
          </button>

          <button
            type="button"
            disabled={!fullDictationValue.trim()}
            onClick={() => void shareText(fullDictationValue)}
            className={`px-3.5 py-1.5 rounded-full text-xs font-medium border inline-flex items-center gap-1.5 cursor-pointer disabled:opacity-40 disabled:cursor-not-allowed ${
              darkTheme
                ? 'border-white/15 hover:bg-white/6'
                : 'border-slate-300 hover:bg-slate-100'
            }`}
          >
            <Share2 className="w-3.5 h-3.5" />
            Share
          </button>

          <button
            type="button"
            disabled={!fullDictationValue.trim()}
            onClick={saveDictationAsNote}
            className="px-4 py-1.5 rounded-full text-xs font-semibold text-white cursor-pointer disabled:opacity-40 disabled:cursor-not-allowed"
            style={{backgroundColor: accentHex}}
          >
            Save Note
          </button>

          <button
            type="button"
            disabled={!fullDictationValue.trim()}
            onClick={() => {
              setDictationText('');
              setDictationPartial('');
            }}
            className="px-3 py-1.5 rounded-full text-xs font-medium opacity-65 hover:opacity-100 cursor-pointer disabled:opacity-30 disabled:cursor-not-allowed"
          >
            Clear
          </button>
        </div>
      </section>

      {creating && (
        <form
          onSubmit={handleSave}
          className={`rounded-3xl border p-5 space-y-3.5 ${cardSurface}`}
        >
          <input
            type="text"
            value={title}
            onChange={(e) => setTitle(e.target.value)}
            placeholder="Title (e.g. Groceries)"
            className={`w-full rounded-xl border px-3.5 py-2.5 text-sm outline-none ${
              darkTheme
                ? 'bg-slate-950/70 border-white/10 focus:border-white/25'
                : 'bg-slate-50 border-slate-200 focus:border-slate-400'
            }`}
            autoFocus
          />

          <textarea
            value={body}
            onChange={(e) => setBody(e.target.value)}
            rows={3}
            placeholder={
              isChecklist ? 'One item per line\nMilk\nBread\nEggs' : 'Write your note…'
            }
            className={`w-full rounded-xl border px-3.5 py-2.5 text-sm outline-none resize-none ${
              darkTheme
                ? 'bg-slate-950/70 border-white/10 focus:border-white/25'
                : 'bg-slate-50 border-slate-200 focus:border-slate-400'
            }`}
          />

          <div className="flex flex-wrap items-center justify-between gap-4 pt-1">
            <button
              type="button"
              onClick={() => setIsChecklist((v) => !v)}
              className="inline-flex items-center gap-2 text-xs font-medium opacity-85 hover:opacity-100 cursor-pointer"
            >
              {isChecklist ? (
                <CheckSquare className="w-4 h-4" style={{color: accentHex}} />
              ) : (
                <CheckSquare className="w-4 h-4 opacity-30" />
              )}
              Checklist mode
            </button>

            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={() => setCreating(false)}
                className="px-3.5 py-1.5 rounded-full text-xs font-medium opacity-70 hover:opacity-100 cursor-pointer"
              >
                Cancel
              </button>
              <button
                type="submit"
                className="px-4 py-1.5 rounded-full text-xs font-semibold text-white cursor-pointer"
                style={{backgroundColor: accentHex}}
              >
                Save
              </button>
            </div>
          </div>
        </form>
      )}

      {notes.length === 0 && !creating ? (
        <div className={`rounded-3xl border p-8 text-center space-y-2 ${cardSurface}`}>
          <p className="text-base font-display font-semibold">No saved notes or lists yet</p>
          <p className="text-xs opacity-65 max-w-xs mx-auto leading-relaxed">
            Use <strong>Voice Dictation</strong> above, tap <strong>New</strong>, or ask Echo to
            &ldquo;Make a shopping list&rdquo;.
          </p>
        </div>
      ) : (
        <div className="space-y-3">
          {notes.map((note) => {
            const copyPayload = `${note.title}\n${note.items.join('\n')}`.trim();
            return (
              <article key={note.id} className={`rounded-3xl border p-5 space-y-3 ${cardSurface}`}>
                <div className="flex items-start justify-between gap-3">
                  <h2 className="text-base font-display font-semibold min-w-0 break-words">
                    {note.title}
                  </h2>
                  <div className="flex items-center gap-1 shrink-0">
                    <button
                      type="button"
                      onClick={() => void copyText(copyPayload, note.id)}
                      className="p-1.5 rounded-full opacity-55 hover:opacity-100 hover:bg-white/10 transition-colors cursor-pointer"
                      aria-label={`Copy ${note.title}`}
                      title="Copy note"
                    >
                      {copiedId === note.id ? (
                        <Check className="w-4 h-4" style={{color: accentHex}} />
                      ) : (
                        <Copy className="w-4 h-4" />
                      )}
                    </button>
                    <button
                      type="button"
                      onClick={() => deleteNote(note.id)}
                      className="p-1.5 rounded-full opacity-50 hover:opacity-100 hover:bg-red-500/10 hover:text-red-400 transition-colors cursor-pointer"
                      aria-label={`Delete ${note.title}`}
                    >
                      <Trash2 className="w-4 h-4" />
                    </button>
                  </div>
                </div>

                {note.isChecklist ? (
                  <>
                    {note.items.length === 0 ? (
                      <p className="text-xs opacity-55">Empty list</p>
                    ) : (
                      <ul className="space-y-2">
                        {note.items.map((item, idx) => {
                          const checked = !!checkedMap[`${note.id}_${idx}`];
                          return (
                            <li key={idx}>
                              <button
                                type="button"
                                onClick={() => toggleItem(note.id, idx)}
                                className="w-full flex items-center gap-2.5 text-left text-sm cursor-pointer group"
                              >
                                {checked ? (
                                  <CheckSquare
                                    className="w-4 h-4 shrink-0"
                                    style={{color: accentHex}}
                                  />
                                ) : (
                                  <CheckSquare className="w-4 h-4 shrink-0 opacity-25 group-hover:opacity-65" />
                                )}
                                <span
                                  className={`min-w-0 break-words ${
                                    checked ? 'line-through opacity-45' : ''
                                  }`}
                                >
                                  {item}
                                </span>
                              </button>
                            </li>
                          );
                        })}
                      </ul>
                    )}

                    <form
                      onSubmit={(e) => {
                        e.preventDefault();
                        addItem(note.id);
                      }}
                      className="flex items-center gap-2 pt-1"
                    >
                      <input
                        type="text"
                        value={quickAdd[note.id] || ''}
                        onChange={(e) =>
                          setQuickAdd((prev) => ({...prev, [note.id]: e.target.value}))
                        }
                        placeholder="Add item…"
                        className={`flex-1 min-w-0 rounded-xl border px-3 py-1.5 text-xs outline-none ${
                          darkTheme
                            ? 'bg-slate-950/60 border-white/10 focus:border-white/25'
                            : 'bg-slate-50 border-slate-200 focus:border-slate-400'
                        }`}
                      />
                      <button
                        type="submit"
                        className="px-3 py-1.5 rounded-xl text-xs font-semibold text-white shrink-0 cursor-pointer"
                        style={{backgroundColor: accentHex}}
                      >
                        Add
                      </button>
                    </form>
                  </>
                ) : (
                  <p className="text-sm opacity-85 whitespace-pre-wrap break-words leading-relaxed">
                    {note.items.join('\n')}
                  </p>
                )}
              </article>
            );
          })}
        </div>
      )}
    </div>
  );
};

