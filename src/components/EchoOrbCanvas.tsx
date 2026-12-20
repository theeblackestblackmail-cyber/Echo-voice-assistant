import React, {useEffect, useRef} from 'react';
import {VoiceState} from '../engine/echoSimulatorEngine';
import {hexToRgb} from './ColorWheel';

interface EchoOrbCanvasProps {
  voiceState: VoiceState;
  audioLevel: number;
  accentHex?: string;
  secondaryHex?: string;
  size?: number;
  onClick: () => void;
}

export const EchoOrbCanvas: React.FC<EchoOrbCanvasProps> = ({
  voiceState,
  audioLevel,
  accentHex = '#7C3AED',
  secondaryHex = '#06B6D4',
  size = 168,
  onClick,
}) => {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const stateRef = useRef({voiceState, audioLevel, accentHex, secondaryHex});
  stateRef.current = {voiceState, audioLevel, accentHex, secondaryHex};

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    let rafId = 0;
    const dpr = window.devicePixelRatio || 1;
    canvas.width = size * dpr;
    canvas.height = size * dpr;
    ctx.scale(dpr, dpr);

    const start = performance.now();

    const render = (now: number) => {
      const t = (now - start) / 1000;
      const {voiceState: vs, audioLevel: lvl, accentHex: aHex, secondaryHex: sHex} = stateRef.current;
      const [ar, ag, ab] = hexToRgb(aHex);
      const [sr, sg, sb] = hexToRgb(sHex);

      ctx.clearRect(0, 0, size, size);

      const cx = size / 2;
      const cy = size / 2;
      const baseR = size * 0.28;

      let scale = 1 + Math.sin(t * 2.1) * 0.04;
      if (vs === 'listening') {
        scale = 1.05 + lvl * 0.28 + Math.sin(t * 7) * 0.03;
      } else if (vs === 'thinking') {
        scale = 1.02 + Math.sin(t * 5) * 0.03;
      } else if (vs === 'speaking') {
        scale = 1.03 + Math.abs(Math.sin(t * 6)) * 0.1;
      }

      const r = baseR * scale;

      // Ambient halo
      const halo = ctx.createRadialGradient(cx, cy, r * 0.25, cx, cy, r * 1.95);
      halo.addColorStop(
        0,
        vs === 'idle' ? `rgba(${ar}, ${ag}, ${ab}, 0.34)` : `rgba(${sr}, ${sg}, ${sb}, 0.44)`
      );
      halo.addColorStop(0.55, `rgba(${ar}, ${ag}, ${ab}, 0.15)`);
      halo.addColorStop(1, `rgba(${ar}, ${ag}, ${ab}, 0)`);
      ctx.fillStyle = halo;
      ctx.beginPath();
      ctx.arc(cx, cy, r * 1.95, 0, Math.PI * 2);
      ctx.fill();

      // Outward ripple ring while speaking or listening
      if (vs === 'speaking' || vs === 'listening') {
        const progress = (t * 0.9) % 1;
        ctx.strokeStyle = `rgba(${sr}, ${sg}, ${sb}, ${(1 - progress) * 0.58})`;
        ctx.lineWidth = 2;
        ctx.beginPath();
        ctx.arc(cx, cy, r + progress * r * 0.82, 0, Math.PI * 2);
        ctx.stroke();
      }

      // Rotating gradient core
      const angle = vs === 'thinking' ? t * 4.5 : t * 0.85;
      const gx1 = cx + Math.cos(angle) * r;
      const gy1 = cy + Math.sin(angle) * r;
      const gx2 = cx - Math.cos(angle) * r;
      const gy2 = cy - Math.sin(angle) * r;

      const grad = ctx.createLinearGradient(gx1, gy1, gx2, gy2);
      if (vs === 'thinking') {
        grad.addColorStop(0, sHex);
        grad.addColorStop(0.5, '#F8FAFC');
        grad.addColorStop(1, aHex);
      } else {
        grad.addColorStop(0, aHex);
        grad.addColorStop(1, sHex);
      }

      ctx.fillStyle = grad;
      ctx.beginPath();
      ctx.arc(cx, cy, r, 0, Math.PI * 2);
      ctx.fill();

      // Specular sheen
      const sheen = ctx.createRadialGradient(cx - r * 0.3, cy - r * 0.3, 1, cx - r * 0.2, cy - r * 0.2, r * 0.9);
      sheen.addColorStop(0, 'rgba(255,255,255,0.44)');
      sheen.addColorStop(1, 'rgba(255,255,255,0)');
      ctx.fillStyle = sheen;
      ctx.beginPath();
      ctx.arc(cx, cy, r, 0, Math.PI * 2);
      ctx.fill();

      rafId = requestAnimationFrame(render);
    };

    rafId = requestAnimationFrame(render);
    return () => cancelAnimationFrame(rafId);
  }, [size]);

  return (
    <button
      type="button"
      onClick={onClick}
      aria-label={voiceState === 'listening' ? 'Stop listening' : 'Activate Echo voice orb'}
      className="relative inline-flex items-center justify-center rounded-full focus-visible:outline-2 focus-visible:outline-offset-4 transition-transform active:scale-95 cursor-pointer"
      style={{width: size, height: size, outlineColor: accentHex}}
    >
      <canvas ref={canvasRef} style={{width: size, height: size}} />
    </button>
  );
};
