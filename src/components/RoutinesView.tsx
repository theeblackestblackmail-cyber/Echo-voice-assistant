import React, {useState} from 'react';
import {Clock, Mic, Play, Plus, Sparkles, Trash2} from 'lucide-react';
import {
  ECHO_ACTION_DICTATE_NOTES,
  SimHistoryEntry,
  SimRoutine,
} from '../engine/echoSimulatorEngine';

interface RoutinesViewProps {
  darkTheme: boolean;
  accentHex: string;
  secondaryHex: string;
  routines: SimRoutine[];
  history: SimHistoryEntry[];
  onChangeRoutines: (next: SimRoutine[]) => void;
  onRunRoutine: (triggerPhrase: string) => void;
  onClearHistory: () => void;
}

function formatTime(ts: number): string {
  return new Intl.DateTimeFormat(undefined, {
    hour: 'numeric',
    minute: '2-digit',
  }).format(new Date(ts));
}

function formatStepLabel(step: string): string {
  if (step.trim() === ECHO_ACTION_DICTATE_NOTES) {
    return 'Open Notes & start live voice dictation';
  }
  return step;
}

export const RoutinesView: React.FC<RoutinesViewProps> = ({
  darkTheme,
  accentHex,
  secondaryHex,
  routines,
  history,
  onChangeRoutines,
  onRunRoutine,
  onClearHistory,
}) => {
  const [creating, setCreating] = useState(false);
  const [name, setName] = useState('');
  const [phrase, setPhrase] = useState('');
  const [stepsText, setStepsText] = useState(ECHO_ACTION_DICTATE_NOTES);

  const cardSurface = darkTheme
    ? 'bg-slate-900/65 border-white/8'
    : 'bg-white border-slate-200/90 shadow-xs';

  const applyDictatePreset = () => {
    setName('Random Idea Dictation');
    setPhrase('open notes and start dictating');
    setStepsText(ECHO_ACTION_DICTATE_NOTES);
  };

  const applyMorningPreset = () => {
    setName('Morning Briefing');
    setPhrase('start my day');
    setStepsText("What's the weather today?\nTell me a fun fact");
  };

  const handleSave = (e: React.FormEvent) => {
    e.preventDefault();
    const steps = stepsText
      .split('\n')
      .map((s) => s.trim())
      .filter(Boolean);
    if (!name.trim() || !phrase.trim() || steps.length === 0) return;
    onChangeRoutines([
      {
        id: `rt_${Date.now()}`,
        name: name.trim(),
        triggerPhrase: phrase.trim(),
        steps,
      },
      ...routines,
    ]);
    setName('');
    setPhrase('');
    setStepsText(ECHO_ACTION_DICTATE_NOTES);
    setCreating(false);
  };

  const isDictateSelected = stepsText.trim() === ECHO_ACTION_DICTATE_NOTES;

  return (
    <div className="max-w-2xl mx-auto px-4 pt-6 pb-36 space-y-6">
      <div className="flex items-start justify-between gap-4">
        <div className="min-w-0">
          <h1 className="text-2xl sm:text-3xl font-display font-bold tracking-tight">
            Custom Commands
          </h1>
          <p className="text-sm opacity-65 mt-1">
            Teach Echo your own phrases to open Notes dictation or chain actions.
          </p>
        </div>

        <button
          type="button"
          onClick={() => setCreating((v) => !v)}
          className="px-4 py-2 rounded-full text-xs font-semibold text-white inline-flex items-center gap-1.5 shrink-0 cursor-pointer transition-transform active:scale-95"
          style={{background: `linear-gradient(135deg, ${accentHex}, ${secondaryHex})`}}
        >
          <Plus className="w-4 h-4" />
          Add
        </button>
      </div>

      {creating && (
        <form onSubmit={handleSave} className={`rounded-3xl border p-5 space-y-3.5 ${cardSurface}`}>
          <div className="space-y-1.5">
            <p className="text-[11px] font-semibold uppercase tracking-wider opacity-55">
              Quick Presets
            </p>
            <div className="flex flex-wrap gap-2">
              <button
                type="button"
                onClick={applyDictatePreset}
                className="px-3 py-1.5 rounded-full text-xs font-medium border inline-flex items-center gap-1.5 cursor-pointer transition-colors"
                style={
                  isDictateSelected
                    ? {
                        borderColor: accentHex,
                        backgroundColor: darkTheme
                          ? `color-mix(in srgb, ${accentHex} 22%, transparent)`
                          : `color-mix(in srgb, ${accentHex} 12%, transparent)`,
                        color: accentHex,
                      }
                    : {
                        borderColor: darkTheme ? 'rgba(255,255,255,0.14)' : '#CBD5E1',
                      }
                }
              >
                <Mic className="w-3.5 h-3.5" />
                Open Notes & Dictate
              </button>

              <button
                type="button"
                onClick={applyMorningPreset}
                className={`px-3 py-1.5 rounded-full text-xs font-medium border inline-flex items-center gap-1.5 cursor-pointer transition-colors ${
                  darkTheme
                    ? 'border-white/15 hover:bg-white/6'
                    : 'border-slate-300 hover:bg-slate-100'
                }`}
              >
                <Sparkles className="w-3.5 h-3.5" />
                Morning Briefing
              </button>
            </div>
          </div>

          <input
            type="text"
            value={name}
            onChange={(e) => setName(e.target.value)}
            placeholder="Command name (e.g. Random Idea)"
            className={`w-full rounded-xl border px-3.5 py-2.5 text-sm outline-none ${
              darkTheme
                ? 'bg-slate-950/70 border-white/10 focus:border-white/25'
                : 'bg-slate-50 border-slate-200 focus:border-slate-400'
            }`}
            autoFocus
          />

          <input
            type="text"
            value={phrase}
            onChange={(e) => setPhrase(e.target.value)}
            placeholder='When I say (e.g. "open notes and take my idea")'
            className={`w-full rounded-xl border px-3.5 py-2.5 text-sm outline-none ${
              darkTheme
                ? 'bg-slate-950/70 border-white/10 focus:border-white/25'
                : 'bg-slate-50 border-slate-200 focus:border-slate-400'
            }`}
          />

          <textarea
            value={stepsText}
            onChange={(e) => setStepsText(e.target.value)}
            rows={3}
            placeholder={`One action per line (or ${ECHO_ACTION_DICTATE_NOTES})`}
            className={`w-full rounded-xl border px-3.5 py-2.5 text-sm outline-none resize-none ${
              darkTheme
                ? 'bg-slate-950/70 border-white/10 focus:border-white/25'
                : 'bg-slate-50 border-slate-200 focus:border-slate-400'
            }`}
          />

          <div className="flex flex-wrap justify-end gap-2 pt-1">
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
              Save Command
            </button>
          </div>
        </form>
      )}

      <div className="space-y-3">
        {routines.map((rt) => (
          <article key={rt.id} className={`rounded-3xl border p-5 space-y-3 ${cardSurface}`}>
            <div className="flex items-start justify-between gap-3">
              <div className="min-w-0">
                <h2 className="text-base font-display font-semibold break-words">{rt.name}</h2>
                <p className="text-xs font-medium mt-0.5 break-words" style={{color: accentHex}}>
                  Say &ldquo;{rt.triggerPhrase}&rdquo;
                </p>
              </div>
              <div className="flex items-center gap-1.5 shrink-0">
                <button
                  type="button"
                  onClick={() => onRunRoutine(rt.triggerPhrase)}
                  className="w-9 h-9 rounded-full text-white inline-flex items-center justify-center cursor-pointer transition-transform active:scale-95"
                  style={{backgroundColor: accentHex}}
                  aria-label={`Run ${rt.name}`}
                >
                  <Play className="w-4 h-4 ml-0.5" />
                </button>
                <button
                  type="button"
                  onClick={() => onChangeRoutines(routines.filter((r) => r.id !== rt.id))}
                  className="p-2 rounded-full opacity-50 hover:opacity-100 hover:bg-red-500/10 hover:text-red-400 transition-colors cursor-pointer"
                  aria-label={`Delete ${rt.name}`}
                >
                  <Trash2 className="w-4 h-4" />
                </button>
              </div>
            </div>

            <ol className="space-y-1 text-xs opacity-75">
              {rt.steps.map((step, i) => (
                <li key={i} className="break-words">
                  <span className="font-mono opacity-60 mr-1.5">{i + 1}.</span>
                  {formatStepLabel(step)}
                </li>
              ))}
            </ol>
          </article>
        ))}
      </div>

      {/* Recent Command History */}
      <section className="space-y-3 pt-2">
        <div className="flex items-center justify-between">
          <h2 className="text-lg font-display font-semibold inline-flex items-center gap-2">
            <Clock className="w-4 h-4 opacity-60" />
            Recent Activity
          </h2>
          {history.length > 0 && (
            <button
              type="button"
              onClick={onClearHistory}
              className="text-xs font-medium opacity-60 hover:opacity-100 cursor-pointer"
            >
              Clear
            </button>
          )}
        </div>

        {history.length === 0 ? (
          <div className={`rounded-2xl border p-5 text-xs opacity-60 ${cardSurface}`}>
            Your recent voice requests will appear here.
          </div>
        ) : (
          <div className="space-y-2">
            {history.slice(0, 12).map((entry) => (
              <div
                key={entry.id}
                className={`rounded-2xl border px-4 py-3 ${cardSurface}`}
              >
                <div className="flex items-baseline justify-between gap-3">
                  <p className="text-sm font-medium truncate">&ldquo;{entry.commandText}&rdquo;</p>
                  <span className="text-[11px] font-mono opacity-50 shrink-0">
                    {formatTime(entry.timestamp)}
                  </span>
                </div>
                <p className="text-xs opacity-65 mt-0.5 line-clamp-2">{entry.responseText}</p>
              </div>
            ))}
          </div>
        )}
      </section>
    </div>
  );
};
