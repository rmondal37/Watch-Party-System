import { EMOJIS } from '../api/types';

export interface FloatingReaction {
  id: string;
  emoji: string;
  name?: string;
  left: number;
}

export function ReactionBar({ onReact }: { onReact(emoji: string): void }) {
  return (
    <div className="reaction-bar" data-testid="reaction-bar">
      {EMOJIS.map((e) => (
        <button key={e} className="emoji" onClick={() => onReact(e)} aria-label={`React ${e}`}>{e}</button>
      ))}
    </div>
  );
}

/** Emojis floating up over the video for a couple of seconds. */
export function FloatingReactions({ items }: { items: FloatingReaction[] }) {
  return (
    <div className="floating-layer">
      {items.map((r) => (
        <span key={r.id} className="floating" style={{ left: `${r.left}%` }}>
          {r.emoji}
          {r.name && <small>{r.name}</small>}
        </span>
      ))}
    </div>
  );
}
