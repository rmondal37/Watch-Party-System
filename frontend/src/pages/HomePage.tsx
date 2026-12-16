import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Api, ApiError } from '../api/http';
import { getAuth } from '../api/session';
import type { PartySummary, Video } from '../api/types';

const PHONE = /^\+?[\d\s\-()]{10,16}$/;

function toLocalInput(d: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

/** Create a watch party (HLD: POST /watchParties -> url) and list the ones you host or are invited to. */
export function HomePage() {
  const [videos, setVideos] = useState<Video[]>([]);
  const [parties, setParties] = useState<PartySummary[]>([]);
  const [loadError, setLoadError] = useState<string | null>(null);

  const refresh = () => Api.myParties().then(setParties).catch((e: ApiError) => setLoadError(e.message));

  useEffect(() => {
    Api.videos().then(setVideos).catch((e: ApiError) => setLoadError(e.message));
    void refresh();
  }, []);

  return (
    <div className="home">
      {loadError && <p className="error">{loadError}</p>}
      <CreateParty videos={videos} onCreated={refresh} />
      <section className="panel">
        <h3>Your watch parties</h3>
        {parties.length === 0 && <p className="muted">None yet.</p>}
        <ul className="party-list" data-testid="party-list">
          {parties.map((p) => (
            <li key={p.id}>
              <div>
                <strong>{p.videoTitle}</strong>{' '}
                <span className={`badge status-${p.status}`}>{p.status}</span>
                <div className="muted small">
                  {p.host ? 'You are hosting' : `Hosted by ${p.creatorName}`} ·{' '}
                  {new Date(p.scheduledStartTime).toLocaleString()}
                  {p.host && p.allowList && ` · invited: ${p.allowList.join(', ') || 'nobody yet'}`}
                </div>
              </div>
              {p.url && p.status !== 'ENDED' && (
                <Link className="button secondary" to={new URL(p.url).pathname}>Open</Link>
              )}
            </li>
          ))}
        </ul>
      </section>
    </div>
  );
}

/** True if a typed number is the logged-in user's own (formatting and a +91 prefix are ignored). */
function isOwnNumber(raw: string): boolean {
  const mine = getAuth()?.user.phoneNumber;
  const digits = raw.replace(/\D/g, '');
  return !!mine && digits.length >= mine.length && digits.endsWith(mine);
}

function CreateParty({ videos, onCreated }: { videos: Video[]; onCreated(): void }) {
  const now = new Date();
  const [videoId, setVideoId] = useState('');
  const [start, setStart] = useState(toLocalInput(now));
  const [end, setEnd] = useState(toLocalInput(new Date(now.getTime() + 2 * 3600_000)));
  const [invitees, setInvitees] = useState<string[]>([]);
  const [draft, setDraft] = useState('');
  const [fields, setFields] = useState<Record<string, string>>({});
  const [error, setError] = useState<string | null>(null);
  const [created, setCreated] = useState<{ url: string } | null>(null);

  useEffect(() => {
    if (!videoId && videos.length) setVideoId(videos[0].id);
  }, [videos, videoId]);

  const addInvitee = () => {
    const v = draft.trim().replace(/,$/, '');
    if (!v) return;
    if (!PHONE.test(v)) {
      setFields({ ...fields, allowList: `Invalid phone number: ${v}` });
      return;
    }
    if (isOwnNumber(v)) {
      setFields({ ...fields, allowList: "That's your own number: invite someone else" });
      return;
    }
    if (!invitees.includes(v)) setInvitees([...invitees, v]);
    setDraft('');
    setFields({ ...fields, allowList: '' });
  };

  // A watch party needs at least one invitee besides the host (the server enforces this too).
  const pending = draft.trim();
  const canCreate = invitees.length > 0 || (PHONE.test(pending) && !isOwnNumber(pending));

  const submit = async () => {
    setError(null);
    setFields({});
    try {
      const res = await Api.createParty({
        videoId,
        scheduledStartTime: new Date(start).toISOString(),
        scheduledEndTime: new Date(end).toISOString(),
        allowList: draft.trim() ? [...invitees, draft.trim()] : invitees,
      });
      setCreated(res);
      setInvitees([]);
      setDraft('');
      onCreated();
    } catch (e) {
      const err = e as ApiError;
      setError(err.message);
      setFields(err.fields ?? {});
    }
  };

  return (
    <section className="panel create" data-testid="create-party">
      <h3>Create a watch party</h3>
      <div className="form">
        <label>Video
          <select value={videoId} onChange={(e) => setVideoId(e.target.value)} data-testid="video">
            {videos.map((v) => (
              <option key={v.id} value={v.id}>{v.title} · {v.type}</option>
            ))}
          </select>
          {fields.videoId && <span className="error">{fields.videoId}</span>}
        </label>
        <div className="row">
          <label>Starts
            <input type="datetime-local" value={start} onChange={(e) => setStart(e.target.value)} />
            {fields.scheduledStartTime && <span className="error">{fields.scheduledStartTime}</span>}
          </label>
          <label>Ends
            <input type="datetime-local" value={end} onChange={(e) => setEnd(e.target.value)} />
            {fields.scheduledEndTime && <span className="error">{fields.scheduledEndTime}</span>}
          </label>
        </div>
        <label>Invite by phone number (the allowList)
          <div className="chips">
            {invitees.map((p) => (
              <span key={p} className="chip">
                {p} <button onClick={() => setInvitees(invitees.filter((x) => x !== p))} aria-label={`Remove ${p}`}>×</button>
              </span>
            ))}
            <input value={draft} placeholder="9000000002, then Enter" data-testid="invitee"
                   onChange={(e) => setDraft(e.target.value)}
                   onKeyDown={(e) => { if (e.key === 'Enter' || e.key === ',') { e.preventDefault(); addInvitee(); } }}
                   onBlur={addInvitee} />
          </div>
          {fields.allowList && <span className="error">{fields.allowList}</span>}
        </label>
        {error && !Object.keys(fields).length && <p className="error">{error}</p>}
        <button className="primary" onClick={() => void submit()} data-testid="create" disabled={!canCreate}
                title={canCreate ? undefined : 'Invite at least one person first'}>Create watch party</button>
        {!canCreate && <p className="muted">Invite at least one person to create the watch party.</p>}
      </div>
      {created && (
        <div className="created" data-testid="created">
          <p>Watch party created. Share this link with your invitees:</p>
          <div className="row">
            <input readOnly value={created.url} data-testid="share-url" onFocus={(e) => e.target.select()} />
            <button className="secondary" onClick={() => void navigator.clipboard?.writeText(created.url)}>Copy</button>
            <Link className="button primary" to={new URL(created.url).pathname}>Open</Link>
          </div>
        </div>
      )}
    </section>
  );
}
