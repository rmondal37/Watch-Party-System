import { useEffect, useState } from 'react';

/** Volume, mute and fullscreen: the only player controls viewers get. */
export function VolumeControl({ video, container }: {
  video: React.RefObject<HTMLVideoElement>;
  container: React.RefObject<HTMLDivElement>;
}) {
  const [volume, setVolume] = useState(1);
  const [muted, setMuted] = useState(false);

  useEffect(() => {
    if (video.current) {
      video.current.volume = volume;
      video.current.muted = muted;
    }
  }, [video, volume, muted]);

  const fullscreen = () => {
    if (document.fullscreenElement) void document.exitFullscreen();
    else void container.current?.requestFullscreen();
  };

  return (
    <div className="volume">
      <button className="icon" onClick={() => setMuted(!muted)} title={muted ? 'Unmute' : 'Mute'}>
        {muted || volume === 0 ? '🔇' : '🔊'}
      </button>
      <input type="range" min={0} max={1} step={0.05} value={muted ? 0 : volume} aria-label="Volume"
             onChange={(e) => { setVolume(Number(e.target.value)); setMuted(false); }} />
      <button className="icon" onClick={fullscreen} title="Fullscreen">⛶</button>
    </div>
  );
}
