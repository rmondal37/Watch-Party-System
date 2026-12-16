import { createRoot } from 'react-dom/client';
import { App } from './App';
import './styles.css';

// No <StrictMode>: in dev it mounts effects twice, which would open two WebSocket sessions per tab
// and make presence / host-session behaviour confusing to observe.
createRoot(document.getElementById('root')!).render(<App />);
