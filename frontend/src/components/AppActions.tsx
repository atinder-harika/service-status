import { useEffect, useState } from 'react';
import { alertsAreOn, canAlert, turnAlertsOff, turnAlertsOn } from '../services/alerts';

/** Chrome and Edge only. Other browsers install from their own menu. */
interface InstallPrompt extends Event {
  prompt(): Promise<unknown>;
}

const onAppleMobile = /iPhone|iPad/.test(navigator.userAgent);

/** Install the page as an app, and turn push alerts on or off for this browser. */
export default function AppActions() {
  const [install, setInstall] = useState<InstallPrompt | null>(null);
  const [on, setOn] = useState<boolean | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    const offer = (event: Event) => {
      event.preventDefault();
      setInstall(event as InstallPrompt);
    };
    const installed = () => setInstall(null);
    window.addEventListener('beforeinstallprompt', offer);
    window.addEventListener('appinstalled', installed);
    if (canAlert()) alertsAreOn().then(setOn, () => setOn(false));
    return () => {
      window.removeEventListener('beforeinstallprompt', offer);
      window.removeEventListener('appinstalled', installed);
    };
  }, []);

  const toggle = async () => {
    setBusy(true);
    setError('');
    try {
      await (on ? turnAlertsOff() : turnAlertsOn());
      setOn(!on);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Alerts could not be changed. Try again.');
    }
    setBusy(false);
  };

  const needsHomeScreen = onAppleMobile && !canAlert();
  if (!install && on === null && !needsHomeScreen) return null;

  return (
    <div className="actions">
      {on !== null && (
        <button className={on ? 'quiet' : ''} onClick={toggle} disabled={busy}>
          {on ? 'Turn alerts off' : busy ? 'Turning alerts on…' : 'Alert me when one goes down'}
        </button>
      )}
      {install && (
        <button className="quiet" onClick={() => install.prompt().finally(() => setInstall(null))}>
          Install the app
        </button>
      )}
      {needsHomeScreen && <p>For alerts, tap Share, then Add to Home Screen, and open it from there.</p>}
      <p role="alert">{error}</p>
    </div>
  );
}
