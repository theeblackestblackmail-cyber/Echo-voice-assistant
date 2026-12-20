import React, {useState} from 'react';
import {CheckSquare, Plus, Square, Trash2} from 'lucide-react';
import {SimNote} from '../engine/echoSimulatorEngine';

interface NotesViewProps {
  darkTheme: boolean;
  accentHex: string;
  secondaryHex: string;
  notes: SimNote[];
  onChangeNotes: (next: SimNote[]) => void;
}

export const NotesView: React.FC<NotesViewProps> = ({
  darkTheme,
  accentHex,
  secondaryHex,
  notes,
  onChangeNotes,
}) => {
  const [creating, setCreating] = useState(false);
  const [title, setTitle] = useState('');
  const [body, setBody] = useState('');
  const [isChecklist, setIsChecklist] = useState(true);
  const [checkedMap, setCheckedMap] = useState<Record<string, boolean>>({});
  const [quickAdd, setQuickAdd] = useState<Record<string, string>>({});

  const cardSurface = darkTheme
    ? 'bg-slate-900/65 border-white/8'
    : 'bg-white border-slate-200/90 shadow-xs';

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

  return (
    <div className="max-w-2xl mx-auto px-4 pt-6 pb-36 space-y-5">
      <div className="flex items-start justify-between gap-4">
        <div>
          <h1 className="text-2xl sm:text-3xl font-display font-bold tracking-tight">Notes & Lists</h1>
          <p className="text-sm opacity-65 mt-1">
            Say &ldquo;Make a shopping list&rdquo; or add notes right here.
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

          <div className="flex items-center justify-between gap-4 pt-1">
            <button
              type="button"
              onClick={() => setIsChecklist((v) => !v)}
              className="inline-flex items-center gap-2 text-xs font-medium opacity-85 hover:opacity-100 cursor-pointer"
            >
              {isChecklist ? (
                <CheckSquare className="w-4 h-4" style={{color: accentHex}} />
              ) : (
                <Square className="w-4 h-4 opacity-60" />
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
          <p className="text-base font-display font-semibold">No notes or lists yet</p>
          <p className="text-xs opacity-65 max-w-xs mx-auto leading-relaxed">
            Tap <strong>New</strong> above, or ask Echo to &ldquo;Make a shopping list&rdquo; or
            &ldquo;Take a note: call the dentist tomorrow&rdquo;.
          </p>
        </div>
      ) : (
        <div className="space-y-3">
          {notes.map((note) => (
            <article key={note.id} className={`rounded-3xl border p-5 space-y-3 ${cardSurface}`}>
              <div className="flex items-start justify-between gap-3">
                <h2 className="text-base font-display font-semibold">{note.title}</h2>
                <button
                  type="button"
                  onClick={() => deleteNote(note.id)}
                  className="p-1.5 rounded-full opacity-50 hover:opacity-100 hover:bg-red-500/10 hover:text-red-400 transition-colors cursor-pointer"
                  aria-label={`Delete ${note.title}`}
                >
                  <Trash2 className="w-4 h-4" />
                </button>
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
                                <Square className="w-4 h-4 shrink-0 opacity-45 group-hover:opacity-80" />
                              )}
                              <span className={checked ? 'line-through opacity-45' : ''}>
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
                      className={`flex-1 rounded-xl border px-3 py-1.5 text-xs outline-none ${
                        darkTheme
                          ? 'bg-slate-950/60 border-white/10 focus:border-white/25'
                          : 'bg-slate-50 border-slate-200 focus:border-slate-400'
                      }`}
                    />
                    <button
                      type="submit"
                      className="px-3 py-1.5 rounded-xl text-xs font-semibold text-white cursor-pointer"
                      style={{backgroundColor: accentHex}}
                    >
                      Add
                    </button>
                  </form>
                </>
              ) : (
                <p className="text-sm opacity-85 whitespace-pre-wrap leading-relaxed">
                  {note.items.join('\n')}
                </p>
              )}
            </article>
          ))}
        </div>
      )}
    </div>
  );
};
