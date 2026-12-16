import { useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { Api, ApiError } from '../api/http';
import { saveAuth } from '../api/session';

const DEMO_USERS = [
  { name: 'Alice', phone: '9000000001', note: 'host' },
  { name: 'Bob', phone: '9000000002', note: 'invited' },
  { name: 'Carol', phone: '9000000003', note: 'not invited' },
];

/** Mock phone login (no OTP), standing in for the platform's real login. */
export function LoginPage() {
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const [phone, setPhone] = useState('');
  const [name, setName] = useState('');
  const [tabOnly, setTabOnly] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const login = async (p = phone, n = name) => {
    setBusy(true);
    setError(null);
    try {
      const res = await Api.login(p, n);
      saveAuth(res, tabOnly);
      await Api.registerDevice();
      navigate(params.get('next') ?? '/', { replace: true });
    } catch (e) {
      setError((e as ApiError).message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="screen narrow">
      <h1>Log in</h1>
      <p className="muted">Mock login: enter any phone number, no OTP. New numbers also need a name.</p>
      <form onSubmit={(e) => { e.preventDefault(); void login(); }} className="form">
        <label>Phone number
          <input value={phone} onChange={(e) => setPhone(e.target.value)} placeholder="9000000001" autoFocus
                 data-testid="phone" />
        </label>
        <label>Name (new users)
          <input value={name} onChange={(e) => setName(e.target.value)} placeholder="Your name" data-testid="name" />
        </label>
        <label className="check">
          <input type="checkbox" checked={tabOnly} onChange={(e) => setTabOnly(e.target.checked)}
                 data-testid="tab-only" />
          Demo mode: this tab is a separate device (lets each tab log in as a different user)
        </label>
        {error && <p className="error">{error}</p>}
        <button className="primary" disabled={busy} type="submit" data-testid="login">Log in</button>
      </form>
      <div className="demo-users">
        <span className="muted small">Seeded demo users:</span>
        {DEMO_USERS.map((u) => (
          <button key={u.phone} className="secondary" disabled={busy} onClick={() => void login(u.phone, '')}
                  data-testid={`login-${u.name.toLowerCase()}`}>
            {u.name} <span className="muted small">({u.note})</span>
          </button>
        ))}
      </div>
    </div>
  );
}
