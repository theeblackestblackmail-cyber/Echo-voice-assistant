import React, {useState} from 'react';
import {Clock, Play, Plus, Trash2} from 'lucide-react';
import {SimHistoryEntry, SimRoutine} from '../engine/echoSimulatorEngine';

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
  const [stepsText, setStepsText] = useState("What's the weather today?\nTell me a fun fact");

  const cardSurface = darkTheme
    ? 'bg-slate-900/65 border-white/8'
    : 'bg-white border-slate-200/90 shadow-xs';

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
    setCreating(false);
  };

  return (
    <div className="max-w-2xl mx-auto px-4 pt-6 pb-36 space-y-6">
      <div className="flex items-start justify-between gap-4">
        <div>
          <h1 className="text-2xl sm:text-3xl font-display font-bold tracking-tight">Routines</h1>
          <p className="text-sm opacity-65 mt-1">
            Chain actions together with a single spoken phrase.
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
          <input
            type="text"
            value={name}
            onChange={(e) => setName(e.target.value)}
            placeholder="Routine name (e.g. Good Morning)"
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
            placeholder='Trigger phrase (e.g. "start my day")'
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
            placeholder="One voice command per line"
            className={`w-full rounded-xl border px-3.5 py-2.5 text-sm outline-none resize-none ${
              darkTheme
                ? 'bg-slate-950/70 border-white/10 focus:border-white/25'
                : 'bg-slate-50 border-slate-200 focus:border-slate-400'
            }`}
          />

          <div className="flex justify-end gap-2 pt-1">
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
              Save Routine
            </button>
          </div>
        </form>
      )}

      <div className="space-y-3">
        {routines.map((rt) => (
          <article key={rt.id} className={`rounded-3xl border p-5 space-y-3 ${cardSurface}`}>
            <div className="flex items-start justify-between gap-3">
              <div className="min-w-0">
                <h2 className="text-base font-display font-semibold">{rt.name}</h2>
                <p className="text-xs font-medium mt-0.5" style={{color: accentHex}}>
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
                <li key={i}>
                  <span className="font-mono opacity-60 mr-1.5">{i + 1}.</span>
                  {step}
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
