import type { Participant } from '../api/types';

export function ParticipantList({ participants, myUserId }: { participants: Participant[]; myUserId?: string }) {
  return (
    <div className="panel" data-testid="participants">
      <h3>Watching now · {participants.length}</h3>
      <ul className="participants">
        {participants.map((p) => (
          <li key={p.userId}>
            <span className="avatar">{p.name.slice(0, 1).toUpperCase()}</span>
            <span>
              {p.name}
              {p.userId === myUserId && ' (you)'}
            </span>
            {p.host && <span className="badge">host</span>}
            {p.devices > 1 && <span className="muted small">{p.devices} devices</span>}
          </li>
        ))}
      </ul>
    </div>
  );
}
