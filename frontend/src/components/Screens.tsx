import { Link } from 'react-router-dom';
import { getAuth } from '../api/session';

const ERRORS: Record<string, { title: string; body: string }> = {
  NOT_INVITED: {
    title: "You're not invited to this watch party",
    body: 'Your phone number is not on the invite list. Ask the host to add your number.',
  },
  LINK_NOT_FOUND: { title: 'Link not found', body: 'This watch party link is not valid. Check the link and try again.' },
  PARTY_ENDED: { title: 'This watch party has ended', body: 'The host ended it or its scheduled time is over.' },
  PARTY_NOT_FOUND: { title: 'Watch party not found', body: 'It may have been removed.' },
  HOST_ACTIVE_ELSEWHERE: {
    title: "You're hosting this watch party on another device",
    body: 'A host can control playback from one device at a time. Close the party there first, then reload this page.',
  },
  UNKNOWN_DEVICE: {
    title: 'This device is not registered',
    body: 'Log out and log in again on this device, then reopen the link.',
  },
  NETWORK: { title: "Can't reach the server", body: 'Check that the backend is running (see README).' },
};

export function ErrorScreen({ code, message }: { code: string; message?: string }) {
  const known = ERRORS[code];
  const user = getAuth()?.user;
  return (
    <div className="screen" data-testid="error-screen" data-code={code}>
      <h1>{known?.title ?? 'Something went wrong'}</h1>
      <p>{known?.body ?? message}</p>
      {code === 'NOT_INVITED' && user && (
        <p className="muted">Logged in as {user.name} ({user.phoneNumber}).</p>
      )}
      <Link to="/">← Back to home</Link>
    </div>
  );
}

const ENDED: Record<string, string> = {
  HOST_ENDED: 'The host ended the watch party.',
  HOST_TIMEOUT: "The host didn't come back in time.",
  SCHEDULE_ENDED: 'The scheduled end time was reached.',
  NEVER_STARTED: 'The host never started it before the scheduled end time.',
  VIDEO_FINISHED: 'The video finished. Thanks for watching!',
};

export function EndedScreen({ reason }: { reason: string | null }) {
  return (
    <div className="screen" data-testid="ended-screen" data-reason={reason ?? ''}>
      <h1>The watch party has ended</h1>
      <p>{(reason && ENDED[reason]) ?? ''}</p>
      <Link to="/">← Back to home</Link>
    </div>
  );
}
