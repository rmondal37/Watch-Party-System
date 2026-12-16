import { BrowserRouter, Link, Navigate, Route, Routes, useNavigate } from 'react-router-dom';
import { clearAuth, getAuth, isTabOnly } from './api/session';
import { WS_URL } from './config';
import { HomePage } from './pages/HomePage';
import { LoginPage } from './pages/LoginPage';
import { PartyPage } from './pages/PartyPage';

function Header() {
  const auth = getAuth();
  const navigate = useNavigate();
  return (
    <header className="topbar">
      <Link to="/" className="brand">🍿 Watch Party</Link>
      <div className="topbar-right">
        <span className="muted small" title="WebSocket target (use ?pod=8083 to switch this tab to pod B)">
          pod :{new URL(WS_URL).port}
        </span>
        {auth && (
          <>
            <span data-testid="whoami">
              {auth.user.name} · {auth.user.phoneNumber}
              {isTabOnly() && <span className="badge">this tab only</span>}
            </span>
            <button className="secondary" onClick={() => { clearAuth(); navigate('/login'); }}>Log out</button>
          </>
        )}
      </div>
    </header>
  );
}

function RequireAuth({ children }: { children: JSX.Element }) {
  return getAuth() ? children : <Navigate to="/login" replace />;
}

export function App() {
  return (
    <BrowserRouter>
      <Header />
      <main>
        <Routes>
          <Route path="/login" element={<LoginPage />} />
          <Route path="/w/:code" element={<PartyPage />} />
          <Route path="/" element={<RequireAuth><HomePage /></RequireAuth>} />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
      </main>
    </BrowserRouter>
  );
}
