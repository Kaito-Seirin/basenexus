/*
 * BaseNexus Web Studio — Audio Studio Engine (window.StudioAudio)
 * Offline-first, zero external dependencies.
 *
 * Provides:
 * - Audio catalog loading & upload (sounds, voice_en, voice_ru, workspace, exports)
 * - HiDPI dark-industrial interactive waveform canvas with seconds + Minecraft ticks (20t = 1s)
 * - Draggable Trim In/Out handles & live cyan playhead (mouse + touch Pointer Events)
 * - Real-time Web Audio API FX preview chain with A/B dry/wet bypass and live peak metering
 * - Server-side FFmpeg render & export via POST /api/audio/process
 * - Full state serialization / hydration
 */
(function (global) {
  'use strict';

  const CATEGORIES = ['sounds', 'voice_en', 'voice_ru', 'workspace', 'exports'];
  const TICKS_PER_SECOND = 20;
  const MIN_TRIM_GAP_SEC = 0.02;

  const DEFAULT_FX = Object.freeze({
    preset: 'raw',
    trimStart: 0,
    trimEnd: 0,
    gainDb: 0,
    pitchSemitones: 0,
    speed: 1.0,
    highpassHz: 0,
    lowpassHz: 0,
    echoDelayMs: 0,
    echoDecay: 0,
    distortion: 0,
    fadeInSec: 0,
    fadeOutSec: 0,
    loudnorm: false
  });

  const PRESETS = Object.freeze({
    raw: Object.freeze({
      gainDb: 0,
      pitchSemitones: 0,
      speed: 1.0,
      highpassHz: 0,
      lowpassHz: 0,
      echoDelayMs: 0,
      echoDecay: 0,
      distortion: 0,
      fadeInSec: 0,
      fadeOutSec: 0,
      loudnorm: false
    }),
    cassie_clean: Object.freeze({
      gainDb: 1.5,
      pitchSemitones: 0,
      speed: 1.0,
      highpassHz: 260,
      lowpassHz: 5800,
      echoDelayMs: 110,
      echoDecay: 0.22,
      distortion: 0.08,
      fadeInSec: 0.02,
      fadeOutSec: 0.08,
      loudnorm: true
    }),
    cassie_light: Object.freeze({
      gainDb: 0.5,
      pitchSemitones: 0,
      speed: 1.0,
      highpassHz: 180,
      lowpassHz: 7500,
      echoDelayMs: 65,
      echoDecay: 0.12,
      distortion: 0.04,
      fadeInSec: 0.01,
      fadeOutSec: 0.05,
      loudnorm: true
    }),
    spore_infected: Object.freeze({
      gainDb: 1.0,
      pitchSemitones: -3.5,
      speed: 0.92,
      highpassHz: 140,
      lowpassHz: 2800,
      echoDelayMs: 240,
      echoDecay: 0.48,
      distortion: 0.42,
      fadeInSec: 0.05,
      fadeOutSec: 0.2,
      loudnorm: true
    }),
    alarm_pa: Object.freeze({
      gainDb: 3.0,
      pitchSemitones: 0,
      speed: 1.0,
      highpassHz: 420,
      lowpassHz: 3600,
      echoDelayMs: 185,
      echoDecay: 0.36,
      distortion: 0.32,
      fadeInSec: 0.01,
      fadeOutSec: 0.12,
      loudnorm: true
    }),
    music_master: Object.freeze({
      gainDb: 0,
      pitchSemitones: 0,
      speed: 1.0,
      highpassHz: 35,
      lowpassHz: 16500,
      echoDelayMs: 0,
      echoDecay: 0,
      distortion: 0,
      fadeInSec: 0.15,
      fadeOutSec: 0.5,
      loudnorm: true
    })
  });

  function clamp(value, min, max) {
    const n = Number(value);
    if (!Number.isFinite(n)) return min;
    return Math.min(max, Math.max(min, n));
  }

  function round3(value) {
    return Math.round((Number(value) || 0) * 1000) / 1000;
  }

  function dbToGain(db) {
    return Math.pow(10, clamp(db, -48, 24) / 20);
  }

  function cloneObj(obj) {
    try {
      return JSON.parse(JSON.stringify(obj));
    } catch (_) {
      return {};
    }
  }

  function createEmptyCatalog() {
    return {
      sounds: [],
      voice_en: [],
      voice_ru: [],
      workspace: [],
      exports: []
    };
  }

  function sanitizeFx(input, duration) {
    const src = input && typeof input === 'object' ? input : {};
    const maxDur = Number.isFinite(duration) && duration > 0 ? duration : 0;
    const out = {
      preset: typeof src.preset === 'string' && src.preset.trim() ? src.preset.trim() : 'raw',
      trimStart: round3(Math.max(0, Number(src.trimStart) || 0)),
      trimEnd: round3(Math.max(0, Number(src.trimEnd) || 0)),
      gainDb: round3(clamp(src.gainDb !== undefined ? src.gainDb : DEFAULT_FX.gainDb, -24, 24)),
      pitchSemitones: round3(clamp(src.pitchSemitones !== undefined ? src.pitchSemitones : DEFAULT_FX.pitchSemitones, -12, 12)),
      speed: round3(clamp(src.speed !== undefined ? src.speed : DEFAULT_FX.speed, 0.5, 2.0)),
      highpassHz: Math.round(clamp(src.highpassHz !== undefined ? src.highpassHz : DEFAULT_FX.highpassHz, 0, 4000)),
      lowpassHz: Math.round(clamp(src.lowpassHz !== undefined ? src.lowpassHz : DEFAULT_FX.lowpassHz, 0, 18000)),
      echoDelayMs: Math.round(clamp(src.echoDelayMs !== undefined ? src.echoDelayMs : DEFAULT_FX.echoDelayMs, 0, 1000)),
      echoDecay: round3(clamp(src.echoDecay !== undefined ? src.echoDecay : DEFAULT_FX.echoDecay, 0, 0.85)),
      distortion: round3(clamp(src.distortion !== undefined ? src.distortion : DEFAULT_FX.distortion, 0, 1)),
      fadeInSec: round3(clamp(src.fadeInSec !== undefined ? src.fadeInSec : DEFAULT_FX.fadeInSec, 0, 5)),
      fadeOutSec: round3(clamp(src.fadeOutSec !== undefined ? src.fadeOutSec : DEFAULT_FX.fadeOutSec, 0, 5)),
      loudnorm: Boolean(src.loudnorm)
    };

    if (maxDur > 0) {
      out.trimStart = round3(clamp(out.trimStart, 0, Math.max(0, maxDur - MIN_TRIM_GAP_SEC)));
      if (out.trimEnd <= out.trimStart + 0.001 || out.trimEnd > maxDur) {
        out.trimEnd = round3(maxDur);
      } else {
        out.trimEnd = round3(clamp(out.trimEnd, Math.min(maxDur, out.trimStart + MIN_TRIM_GAP_SEC), maxDur));
      }
    }
    return out;
  }

  function normalizeCategory(raw) {
    const key = String(raw || '').trim().toLowerCase();
    if (CATEGORIES.indexOf(key) !== -1) return key;
    if (key === 'sound' || key === 'sfx') return 'sounds';
    if (key === 'en' || key === 'voice/en') return 'voice_en';
    if (key === 'ru' || key === 'voice/ru') return 'voice_ru';
    if (key === 'export') return 'exports';
    return 'workspace';
  }

  function normalizeClipItem(raw, fallbackCategory) {
    if (!raw || typeof raw !== 'object') return null;
    const sourceType = normalizeCategory(raw.sourceType || raw.category || fallbackCategory);
    const relPath = String(raw.relPath || raw.path || raw.name || '').replace(/^\/+/, '');
    if (!relPath) return null;
    const parts = relPath.split('/');
    const baseName = parts[parts.length - 1] || relPath;
    const dotIdx = baseName.lastIndexOf('.');
    const ext = dotIdx >= 0 ? baseName.slice(dotIdx + 1).toLowerCase() : '';
    const url = raw.url
      ? String(raw.url)
      : `/api/audio/file?sourceType=${encodeURIComponent(sourceType)}&relPath=${encodeURIComponent(relPath)}`;
    return {
      id: `${sourceType}:${relPath}`,
      sourceType,
      category: sourceType,
      relPath,
      name: String(raw.name || baseName),
      url,
      ext,
      format: String(raw.format || ext || ''),
      size: Number.isFinite(Number(raw.size)) ? Number(raw.size) : 0,
      mtime: raw.mtime !== undefined ? raw.mtime : null
    };
  }

  function makeDistortionCurve(amount) {
    const amt = clamp(amount, 0, 1);
    if (amt <= 0.001) return null;
    const samples = 4096;
    const curve = new Float32Array(samples);
    // Smooth saturating tanh drive scaled from gentle warmth to harsh PA clip
    const drive = 1 + amt * 28;
    const norm = Math.tanh(drive);
    for (let i = 0; i < samples; i += 1) {
      const x = (i * 2) / (samples - 1) - 1;
      curve[i] = Math.tanh(x * drive) / norm;
    }
    return curve;
  }

  function computeMonoPeaks(audioBuffer, bucketCount) {
    if (!audioBuffer || audioBuffer.length === 0) return null;
    const count = Math.max(64, Math.min(4096, bucketCount | 0));
    const channels = audioBuffer.numberOfChannels;
    const totalSamples = audioBuffer.length;
    const channelData = [];
    for (let c = 0; c < channels; c += 1) {
      channelData.push(audioBuffer.getChannelData(c));
    }

    const mins = new Float32Array(count);
    const maxs = new Float32Array(count);
    const rms = new Float32Array(count);
    const step = totalSamples / count;

    for (let i = 0; i < count; i += 1) {
      const start = Math.floor(i * step);
      const end = Math.min(totalSamples, Math.max(start + 1, Math.floor((i + 1) * step)));
      // Stride for very long files so peak extraction stays instant
      const span = end - start;
      const stride = span > 2048 ? Math.floor(span / 1024) : 1;
      let minV = 1;
      let maxV = -1;
      let sumSq = 0;
      let samplesRead = 0;

      for (let s = start; s < end; s += stride) {
        let v = 0;
        for (let c = 0; c < channels; c += 1) {
          v += channelData[c][s];
        }
        v /= channels;
        if (v < minV) minV = v;
        if (v > maxV) maxV = v;
        sumSq += v * v;
        samplesRead += 1;
      }

      if (samplesRead === 0) {
        mins[i] = 0;
        maxs[i] = 0;
        rms[i] = 0;
      } else {
        mins[i] = minV;
        maxs[i] = maxV;
        rms[i] = Math.sqrt(sumSq / samplesRead);
      }
    }
    return { count, mins, maxs, rms };
  }

  function chooseRulerStep(durationSec, widthPx) {
    if (!Number.isFinite(durationSec) || durationSec <= 0 || widthPx <= 0) return 1;
    const minLabelSpacingPx = 76;
    const rawStep = (durationSec * minLabelSpacingPx) / widthPx;
    const niceSteps = [0.05, 0.1, 0.25, 0.5, 1, 2, 5, 10, 15, 30, 60, 120, 300];
    for (let i = 0; i < niceSteps.length; i += 1) {
      if (niceSteps[i] >= rawStep) return niceSteps[i];
    }
    return Math.ceil(rawStep / 60) * 60;
  }

  function formatSec(sec) {
    if (!Number.isFinite(sec)) return '0.0s';
    if (sec < 10) return `${sec.toFixed(2)}s`;
    if (sec < 60) return `${sec.toFixed(1)}s`;
    const mins = Math.floor(sec / 60);
    const rem = sec - mins * 60;
    return `${mins}:${rem < 10 ? '0' : ''}${rem.toFixed(1)}`;
  }

  function decodeAudioDataCompat(ctx, arrayBuffer) {
    const copy = arrayBuffer.slice(0);
    return new Promise((resolve, reject) => {
      try {
        const maybePromise = ctx.decodeAudioData(
          copy,
          (decoded) => resolve(decoded),
          (err) => reject(err || new Error('Failed to decode audio data'))
        );
        if (maybePromise && typeof maybePromise.then === 'function') {
          maybePromise.then(resolve, reject);
        }
      } catch (err) {
        reject(err);
      }
    });
  }

  function stripBaseName(name) {
    const s = String(name || 'clip').split('/').pop() || 'clip';
    const dot = s.lastIndexOf('.');
    return dot > 0 ? s.slice(0, dot) : s;
  }

  function readFileAsBase64(file) {
    return new Promise((resolve, reject) => {
      const reader = new FileReader();
      reader.onerror = () => reject(new Error('Failed to read audio file'));
      reader.onload = () => {
        const result = typeof reader.result === 'string' ? reader.result : '';
        const commaIdx = result.indexOf(',');
        const base64 = commaIdx >= 0 ? result.slice(commaIdx + 1) : result;
        if (!base64) {
          reject(new Error('Audio file appears to be empty'));
          return;
        }
        resolve(base64);
      };
      reader.readAsDataURL(file);
    });
  }

  // ---------------------------------------------------------------------------
  // Internal Singleton State
  // ---------------------------------------------------------------------------
  let audioCtx = null;
  let catalog = createEmptyCatalog();
  const bufferCache = new Map();

  let activeClip = null;
  let activeBuffer = null;
  let waveformPeaks = null;
  let duration = 0;

  let fx = sanitizeFx(DEFAULT_FX, 0);
  let customPresets = {};
  let loop = false;
  let bypass = false;
  let isBusy = false;

  // Playback state
  let isPlaying = false;
  let playheadSec = 0;
  let playToken = 0;
  let activeGraph = null;
  let rafId = null;
  let lastFramePerfMs = 0;
  let meterTimeDomain = null;

  // Canvas binding state
  let boundCanvas = null;
  let canvasCleanup = null;
  let dragMode = null; // null | 'trimStart' | 'trimEnd' | 'seek'
  let activePointerId = null;
  let hoverMode = null;

  // Subscribers
  const changeListeners = new Set();
  const meterListeners = new Set();

  function ensureAudioContext() {
    if (audioCtx) return audioCtx;
    const AudioCtx = global.AudioContext || global.webkitAudioContext;
    if (!AudioCtx) {
      throw new Error('Web Audio API is not supported in this browser');
    }
    audioCtx = new AudioCtx();
    return audioCtx;
  }

  function getEffectiveRate() {
    if (bypass) return 1.0;
    const spd = clamp(fx.speed, 0.5, 2.0);
    const pitchFactor = Math.pow(2, clamp(fx.pitchSemitones, -12, 12) / 12);
    return clamp(spd * pitchFactor, 0.25, 4.0);
  }

  function emitChange(reason) {
    const snap = StudioAudio.getState();
    snap.reason = reason || 'update';
    changeListeners.forEach((cb) => {
      try {
        cb(snap);
      } catch (err) {
        if (global.console && global.console.error) {
          global.console.error('[StudioAudio] onChange listener error:', err);
        }
      }
    });
  }

  function emitMeter(data) {
    if (meterListeners.size === 0) return;
    meterListeners.forEach((cb) => {
      try {
        cb(data);
      } catch (err) {
        if (global.console && global.console.error) {
          global.console.error('[StudioAudio] onMeter listener error:', err);
        }
      }
    });
  }

  // ---------------------------------------------------------------------------
  // Live Web Audio Graph & Playback
  // ---------------------------------------------------------------------------
  function teardownGraph() {
    if (!activeGraph) return;
    const g = activeGraph;
    activeGraph = null;
    try {
      if (g.source) {
        g.source.onended = null;
        g.source.stop();
        g.source.disconnect();
      }
    } catch (_) {
      // Source may already be stopped
    }
    const nodes = [
      g.dryGain,
      g.highpass,
      g.lowpass,
      g.shaper,
      g.echoDry,
      g.delay,
      g.feedback,
      g.echoWet,
      g.compressor,
      g.wetGain,
      g.fadeGain,
      g.analyser
    ];
    for (let i = 0; i < nodes.length; i += 1) {
      try {
        if (nodes[i]) nodes[i].disconnect();
      } catch (_) {}
    }
  }

  function applyLiveFxToGraph(g, immediate) {
    if (!g || !audioCtx) return;
    const now = audioCtx.currentTime;
    const tau = immediate ? 0.001 : 0.015;
    const nyquistSafe = Math.min(20000, (audioCtx.sampleRate || 44100) * 0.48);

    const setSmooth = (param, target) => {
      if (!param) return;
      if (immediate) {
        param.setValueAtTime(target, now);
      } else {
        param.setTargetAtTime(target, now, tau);
      }
    };

    // Playback rate
    const rate = getEffectiveRate();
    if (g.source && g.source.playbackRate) {
      setSmooth(g.source.playbackRate, rate);
    }

    // Highpass filter (0 => effectively bypassed at 10Hz)
    const hpHz = fx.highpassHz > 0 ? clamp(fx.highpassHz, 20, 4000) : 10;
    setSmooth(g.highpass.frequency, hpHz);

    // Lowpass filter (0 => bypassed near Nyquist)
    const lpHz = fx.lowpassHz > 0 ? clamp(fx.lowpassHz, 200, Math.min(18000, nyquistSafe)) : nyquistSafe;
    setSmooth(g.lowpass.frequency, lpHz);

    // Distortion curve
    const curveKey = fx.distortion <= 0.001 ? 'none' : String(round3(fx.distortion));
    if (g.lastCurveKey !== curveKey) {
      g.shaper.curve = makeDistortionCurve(fx.distortion);
      g.lastCurveKey = curveKey;
    }

    // Echo delay + feedback
    const echoActive = fx.echoDelayMs > 0 && fx.echoDecay > 0.001;
    setSmooth(g.delay.delayTime, echoActive ? clamp(fx.echoDelayMs / 1000, 0.001, 1.0) : 0.001);
    setSmooth(g.feedback.gain, echoActive ? clamp(fx.echoDecay, 0, 0.85) : 0);
    setSmooth(g.echoWet.gain, echoActive ? clamp(fx.echoDecay, 0, 0.85) : 0);
    setSmooth(g.echoDry.gain, 1.0);

    // Optional mild loudness normalization preview via compressor threshold/ratio
    if (g.compressor) {
      setSmooth(g.compressor.threshold, fx.loudnorm ? -18 : 0);
      setSmooth(g.compressor.ratio, fx.loudnorm ? 4.5 : 1);
      setSmooth(g.compressor.knee, fx.loudnorm ? 12 : 0);
    }

    // Dry vs Wet bypass switch + Gain dB
    const loudnormMakeup = fx.loudnorm ? 1.18 : 1.0;
    const wetLinear = bypass ? 0 : dbToGain(fx.gainDb) * loudnormMakeup;
    const dryLinear = bypass ? 1.0 : 0;

    setSmooth(g.wetGain.gain, wetLinear);
    setSmooth(g.dryGain.gain, dryLinear);
  }

  function scheduleFadeEnvelope(fadeParam, now, trimStart, trimEnd, startPos, rate) {
    const trimSpan = Math.max(MIN_TRIM_GAP_SEC, trimEnd - trimStart);
    let fadeIn = clamp(fx.fadeInSec, 0, 5);
    let fadeOut = clamp(fx.fadeOutSec, 0, 5);
    if (fadeIn + fadeOut > trimSpan) {
      const scale = trimSpan / (fadeIn + fadeOut);
      fadeIn *= scale;
      fadeOut *= scale;
    }

    const srcSpan = Math.max(0.001, trimEnd - startPos);
    const realSpan = srcSpan / rate;

    fadeParam.cancelScheduledValues(now);

    const elapsedFromStart = Math.max(0, startPos - trimStart);
    const fadeOutStartSrc = trimEnd - fadeOut;

    if (fadeIn > 0.001 && elapsedFromStart < fadeIn) {
      const initGain = Math.max(0.0001, elapsedFromStart / fadeIn);
      const inEndTime = now + (fadeIn - elapsedFromStart) / rate;
      fadeParam.setValueAtTime(initGain, now);
      fadeParam.linearRampToValueAtTime(1.0, inEndTime);
    } else if (fadeOut > 0.001 && startPos >= fadeOutStartSrc) {
      const initGain = Math.max(0.0001, (trimEnd - startPos) / fadeOut);
      fadeParam.setValueAtTime(initGain, now);
    } else {
      fadeParam.setValueAtTime(1.0, now);
    }

    if (fadeOut > 0.001) {
      if (startPos >= fadeOutStartSrc) {
        fadeParam.linearRampToValueAtTime(0.0001, now + realSpan);
      } else {
        const outStartTime = now + (fadeOutStartSrc - startPos) / rate;
        fadeParam.setValueAtTime(1.0, outStartTime);
        fadeParam.linearRampToValueAtTime(0.0001, now + realSpan);
      }
    }
  }

  function startPlaybackAt(fromSec) {
    if (!activeBuffer) return Promise.resolve(false);
    const ctx = ensureAudioContext();

    const begin = () => {
      teardownGraph();
      playToken += 1;
      const myToken = playToken;

      const tStart = clamp(fx.trimStart, 0, Math.max(0, duration - MIN_TRIM_GAP_SEC));
      const tEnd = clamp(fx.trimEnd > tStart ? fx.trimEnd : duration, tStart + MIN_TRIM_GAP_SEC, duration);
      let startPos = Number.isFinite(fromSec) ? fromSec : playheadSec;
      if (startPos < tStart || startPos >= tEnd - 0.005) {
        startPos = tStart;
      }

      const source = ctx.createBufferSource();
      source.buffer = activeBuffer;

      // Dry path (for A/B bypass)
      const dryGain = ctx.createGain();

      // Wet FX chain:
      // source -> highpass -> lowpass -> waveShaper -> echo(dry + delay/feedback) -> compressor -> fadeGain -> wetGain -> analyser -> destination
      const highpass = ctx.createBiquadFilter();
      highpass.type = 'highpass';
      highpass.Q.value = 0.707;

      const lowpass = ctx.createBiquadFilter();
      lowpass.type = 'lowpass';
      lowpass.Q.value = 0.707;

      const shaper = ctx.createWaveShaper();
      shaper.oversample = '2x';

      const echoDry = ctx.createGain();
      const delay = ctx.createDelay(2.0);
      const feedback = ctx.createGain();
      const echoWet = ctx.createGain();

      const compressor = ctx.createDynamicsCompressor();
      compressor.attack.value = 0.005;
      compressor.release.value = 0.12;

      const fadeGain = ctx.createGain();
      const wetGain = ctx.createGain();

      const analyser = ctx.createAnalyser();
      analyser.fftSize = 256;
      analyser.smoothingTimeConstant = 0.75;
      meterTimeDomain = new Float32Array(analyser.fftSize);

      // Connect Dry
      source.connect(dryGain);
      dryGain.connect(analyser);

      // Connect Wet
      source.connect(highpass);
      highpass.connect(lowpass);
      lowpass.connect(shaper);

      shaper.connect(echoDry);
      echoDry.connect(compressor);

      shaper.connect(delay);
      delay.connect(feedback);
      feedback.connect(delay);
      delay.connect(echoWet);
      echoWet.connect(compressor);

      compressor.connect(fadeGain);
      fadeGain.connect(wetGain);
      wetGain.connect(analyser);

      analyser.connect(ctx.destination);

      activeGraph = {
        source,
        dryGain,
        highpass,
        lowpass,
        shaper,
        echoDry,
        delay,
        feedback,
        echoWet,
        compressor,
        fadeGain,
        wetGain,
        analyser,
        lastCurveKey: null
      };

      applyLiveFxToGraph(activeGraph, true);

      const rate = getEffectiveRate();
      const now = ctx.currentTime;
      scheduleFadeEnvelope(fadeGain.gain, now, tStart, tEnd, startPos, rate);

      const srcSpan = Math.max(0.001, tEnd - startPos);
      playheadSec = startPos;
      isPlaying = true;
      lastFramePerfMs = performance.now();

      source.onended = () => {
        if (myToken !== playToken) return;
        if (loop && isPlaying && activeBuffer) {
          startPlaybackAt(fx.trimStart);
          return;
        }
        isPlaying = false;
        playheadSec = clamp(fx.trimStart, 0, duration);
        teardownGraph();
        stopAnimationLoop();
        emitMeter({ peak: 0, rms: 0, db: -96, playing: false });
        drawWaveform();
        emitChange('ended');
      };

      try {
        source.start(now, startPos, srcSpan);
      } catch (err) {
        isPlaying = false;
        teardownGraph();
        throw err;
      }

      startAnimationLoop();
      drawWaveform();
      emitChange('play');
      return true;
    };

    if (ctx.state === 'suspended' && typeof ctx.resume === 'function') {
      return ctx.resume().then(begin);
    }
    return Promise.resolve(begin());
  }

  function readLiveMeter() {
    if (!activeGraph || !activeGraph.analyser || !meterTimeDomain || !isPlaying) {
      return { peak: 0, rms: 0, db: -96, playing: false };
    }
    const analyser = activeGraph.analyser;
    if (typeof analyser.getFloatTimeDomainData === 'function') {
      analyser.getFloatTimeDomainData(meterTimeDomain);
    } else {
      const bytes = new Uint8Array(analyser.fftSize);
      analyser.getByteTimeDomainData(bytes);
      for (let i = 0; i < bytes.length; i += 1) {
        meterTimeDomain[i] = (bytes[i] - 128) / 128;
      }
    }
    let peak = 0;
    let sumSq = 0;
    for (let i = 0; i < meterTimeDomain.length; i += 1) {
      const v = Math.abs(meterTimeDomain[i]);
      if (v > peak) peak = v;
      sumSq += v * v;
    }
    const rms = Math.sqrt(sumSq / meterTimeDomain.length);
    const db = peak > 0.00001 ? Math.max(-96, 20 * Math.log10(peak)) : -96;
    return { peak: Math.min(1, peak), rms: Math.min(1, rms), db: round3(db), playing: true };
  }

  function startAnimationLoop() {
    if (rafId !== null) return;
    lastFramePerfMs = performance.now();

    const tick = (nowMs) => {
      if (!isPlaying) {
        rafId = null;
        return;
      }
      const dtSec = Math.max(0, Math.min(0.2, (nowMs - lastFramePerfMs) / 1000));
      lastFramePerfMs = nowMs;

      playheadSec += dtSec * getEffectiveRate();
      const tEnd = fx.trimEnd > fx.trimStart ? fx.trimEnd : duration;
      if (playheadSec > tEnd) {
        playheadSec = tEnd;
      }

      drawWaveform();
      emitMeter(readLiveMeter());

      rafId = global.requestAnimationFrame(tick);
    };

    rafId = global.requestAnimationFrame(tick);
  }

  function stopAnimationLoop() {
    if (rafId !== null && typeof global.cancelAnimationFrame === 'function') {
      global.cancelAnimationFrame(rafId);
    }
    rafId = null;
  }

  // ---------------------------------------------------------------------------
  // HiDPI Waveform + Minecraft Ticks Canvas
  // ---------------------------------------------------------------------------
  const RULER_HEIGHT = 32;
  const PAD_X = 8;

  function timeToCanvasX(sec, cssWidth) {
    if (!duration || duration <= 0) return PAD_X;
    const innerW = Math.max(1, cssWidth - PAD_X * 2);
    return PAD_X + clamp(sec / duration, 0, 1) * innerW;
  }

  function canvasXToTime(x, cssWidth) {
    if (!duration || duration <= 0) return 0;
    const innerW = Math.max(1, cssWidth - PAD_X * 2);
    return clamp((x - PAD_X) / innerW, 0, 1) * duration;
  }

  function drawWaveform() {
    if (!boundCanvas) return;
    const rect = boundCanvas.getBoundingClientRect();
    const cssW = Math.floor(rect.width);
    const cssH = Math.floor(rect.height);
    if (cssW <= 0 || cssH <= 0) return;

    const dpr = Math.min(3, Math.max(1, global.devicePixelRatio || 1));
    const targetW = Math.round(cssW * dpr);
    const targetH = Math.round(cssH * dpr);
    if (boundCanvas.width !== targetW || boundCanvas.height !== targetH) {
      boundCanvas.width = targetW;
      boundCanvas.height = targetH;
    }

    const ctx = boundCanvas.getContext('2d');
    if (!ctx) return;

    ctx.save();
    ctx.scale(dpr, dpr);

    // 1. Background (#0f1520)
    ctx.fillStyle = '#0f1520';
    ctx.fillRect(0, 0, cssW, cssH);

    // Ruler strip background
    const rulerH = Math.min(RULER_HEIGHT, Math.max(22, cssH * 0.28));
    ctx.fillStyle = '#0b1019';
    ctx.fillRect(0, 0, cssW, rulerH);

    // Divider below ruler
    ctx.strokeStyle = '#1e293b';
    ctx.lineWidth = 1;
    ctx.beginPath();
    ctx.moveTo(0, rulerH + 0.5);
    ctx.lineTo(cssW, rulerH + 0.5);
    ctx.stroke();

    const waveTop = rulerH + 2;
    const waveH = Math.max(12, cssH - waveTop - 4);
    const waveMidY = waveTop + waveH * 0.5;

    if (!activeBuffer || !waveformPeaks || duration <= 0) {
      // Empty grid & prompt
      ctx.strokeStyle = '#1e293b';
      ctx.beginPath();
      ctx.moveTo(0, Math.round(waveMidY) + 0.5);
      ctx.lineTo(cssW, Math.round(waveMidY) + 0.5);
      ctx.stroke();

      ctx.fillStyle = '#64748b';
      ctx.font = '12px ui-monospace, SFMono-Regular, Menlo, Consolas, monospace';
      ctx.textAlign = 'center';
      ctx.textBaseline = 'middle';
      ctx.fillText('No audio clip loaded — pick a clip or upload WAV/OGG', cssW * 0.5, waveMidY);
      ctx.restore();
      return;
    }

    // 2. Grid + Dual Ruler (seconds on top, Minecraft ticks 20t = 1s below)
    const stepSec = chooseRulerStep(duration, cssW - PAD_X * 2);
    const minorStep = stepSec / 4;

    ctx.font = '10px ui-monospace, SFMono-Regular, Menlo, Consolas, monospace';
    ctx.textBaseline = 'top';

    // Minor grid lines
    if (minorStep > 0) {
      ctx.strokeStyle = 'rgba(30, 41, 59, 0.45)';
      ctx.lineWidth = 1;
      for (let t = 0; t <= duration + 0.0001; t += minorStep) {
        const x = Math.round(timeToCanvasX(t, cssW)) + 0.5;
        ctx.beginPath();
        ctx.moveTo(x, rulerH - 4);
        ctx.lineTo(x, cssH);
        ctx.stroke();
      }
    }

    // Major grid lines + labels
    for (let t = 0; t <= duration + 0.0001; t += stepSec) {
      const x = Math.round(timeToCanvasX(t, cssW)) + 0.5;
      ctx.strokeStyle = '#1e293b';
      ctx.lineWidth = 1;
      ctx.beginPath();
      ctx.moveTo(x, 0);
      ctx.lineTo(x, cssH);
      ctx.stroke();

      const labelX = Math.min(cssW - 44, x + 3);
      ctx.textAlign = 'left';
      ctx.fillStyle = '#94a3b8';
      ctx.fillText(formatSec(t), labelX, 3);

      const ticks = Math.round(t * TICKS_PER_SECOND);
      ctx.fillStyle = '#38bdf8';
      ctx.fillText(`${ticks}t`, labelX, Math.max(14, rulerH * 0.52));
    }

    // Center zero line
    ctx.strokeStyle = '#1e293b';
    ctx.lineWidth = 1;
    ctx.beginPath();
    ctx.moveTo(PAD_X, Math.round(waveMidY) + 0.5);
    ctx.lineTo(cssW - PAD_X, Math.round(waveMidY) + 0.5);
    ctx.stroke();

    // 3. Waveform bars (#38bdf8)
    const innerW = Math.max(1, cssW - PAD_X * 2);
    const barCount = Math.max(16, Math.floor(innerW / 2));
    const peakCount = waveformPeaks.count;
    const halfAmp = waveH * 0.46;

    const trimStartX = timeToCanvasX(fx.trimStart, cssW);
    const trimEndX = timeToCanvasX(fx.trimEnd > fx.trimStart ? fx.trimEnd : duration, cssW);

    for (let i = 0; i < barCount; i += 1) {
      const frac0 = i / barCount;
      const frac1 = (i + 1) / barCount;
      const p0 = Math.floor(frac0 * peakCount);
      const p1 = Math.max(p0 + 1, Math.min(peakCount, Math.ceil(frac1 * peakCount)));
      let minV = 0;
      let maxV = 0;
      let rmsV = 0;
      for (let p = p0; p < p1; p += 1) {
        if (waveformPeaks.mins[p] < minV) minV = waveformPeaks.mins[p];
        if (waveformPeaks.maxs[p] > maxV) maxV = waveformPeaks.maxs[p];
        if (waveformPeaks.rms[p] > rmsV) rmsV = waveformPeaks.rms[p];
      }

      const x = PAD_X + frac0 * innerW;
      const w = Math.max(1, innerW / barCount - 0.6);
      const yTop = waveMidY - maxV * halfAmp;
      const yBot = waveMidY - minV * halfAmp;
      const barH = Math.max(1.5, yBot - yTop);

      const inTrim = x >= trimStartX && x <= trimEndX;
      ctx.fillStyle = inTrim ? '#38bdf8' : '#1e4b68';
      ctx.fillRect(x, yTop, w, barH);

      // Subtle brighter RMS core inside trim
      if (inTrim && rmsV > 0.01) {
        const rmsH = Math.max(1, rmsV * halfAmp * 2);
        ctx.fillStyle = 'rgba(125, 211, 252, 0.55)';
        ctx.fillRect(x, waveMidY - rmsH * 0.5, w, rmsH);
      }
    }

    // 4. Shaded dimmed regions outside trim range
    ctx.fillStyle = 'rgba(5, 9, 16, 0.62)';
    if (trimStartX > PAD_X) {
      ctx.fillRect(PAD_X, waveTop, trimStartX - PAD_X, waveH);
    }
    const rightEdge = cssW - PAD_X;
    if (trimEndX < rightEdge) {
      ctx.fillRect(trimEndX, waveTop, rightEdge - trimEndX, waveH);
    }

    // 5. Visual Fade In / Fade Out ramps
    const trimDur = Math.max(0, (fx.trimEnd || duration) - fx.trimStart);
    if (!bypass && fx.fadeInSec > 0.005 && trimDur > 0) {
      const fiEndX = timeToCanvasX(Math.min(fx.trimEnd || duration, fx.trimStart + fx.fadeInSec), cssW);
      if (fiEndX > trimStartX + 1) {
        ctx.fillStyle = 'rgba(34, 197, 94, 0.14)';
        ctx.beginPath();
        ctx.moveTo(trimStartX, waveTop + waveH);
        ctx.lineTo(trimStartX, waveTop);
        ctx.lineTo(fiEndX, waveTop);
        ctx.closePath();
        ctx.fill();
      }
    }
    if (!bypass && fx.fadeOutSec > 0.005 && trimDur > 0) {
      const foStartX = timeToCanvasX(Math.max(fx.trimStart, (fx.trimEnd || duration) - fx.fadeOutSec), cssW);
      if (trimEndX > foStartX + 1) {
        ctx.fillStyle = 'rgba(245, 158, 11, 0.14)';
        ctx.beginPath();
        ctx.moveTo(foStartX, waveTop);
        ctx.lineTo(trimEndX, waveTop);
        ctx.lineTo(trimEndX, waveTop + waveH);
        ctx.closePath();
        ctx.fill();
      }
    }

    // 6. Trim In Handle (#22c55e)
    drawTrimHandle(ctx, trimStartX, waveTop, cssH, '#22c55e', 'IN', true, dragMode === 'trimStart' || hoverMode === 'trimStart');

    // 7. Trim Out Handle (#f59e0b)
    drawTrimHandle(ctx, trimEndX, waveTop, cssH, '#f59e0b', 'OUT', false, dragMode === 'trimEnd' || hoverMode === 'trimEnd');

    // 8. Live Playhead (#22d3ee)
    const playX = timeToCanvasX(playheadSec, cssW);
    ctx.save();
    ctx.strokeStyle = '#22d3ee';
    ctx.lineWidth = 2;
    ctx.beginPath();
    ctx.moveTo(playX, 0);
    ctx.lineTo(playX, cssH);
    ctx.stroke();

    // Playhead top marker triangle
    ctx.fillStyle = '#22d3ee';
    ctx.beginPath();
    ctx.moveTo(playX - 5, 0);
    ctx.lineTo(playX + 5, 0);
    ctx.lineTo(playX, 7);
    ctx.closePath();
    ctx.fill();
    ctx.restore();

    ctx.restore();
  }

  function drawTrimHandle(ctx, x, topY, bottomY, color, label, alignRight, highlighted) {
    const px = Math.round(x) + 0.5;
    ctx.save();
    ctx.strokeStyle = color;
    ctx.lineWidth = highlighted ? 2.5 : 1.75;
    ctx.beginPath();
    ctx.moveTo(px, topY);
    ctx.lineTo(px, bottomY);
    ctx.stroke();

    // Flag tag at top of waveform area
    const tagW = 24;
    const tagH = 14;
    const tagX = alignRight ? px : px - tagW;
    ctx.fillStyle = color;
    ctx.fillRect(tagX, topY, tagW, tagH);

    ctx.fillStyle = '#071018';
    ctx.font = 'bold 9px ui-monospace, SFMono-Regular, Menlo, Consolas, monospace';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    ctx.fillText(label, tagX + tagW * 0.5, topY + tagH * 0.5 + 0.5);
    ctx.restore();
  }

  function hitTestCanvas(clientX, pointerType) {
    if (!boundCanvas || !activeBuffer || duration <= 0) return null;
    const rect = boundCanvas.getBoundingClientRect();
    const x = clientX - rect.left;
    const hitRadius = pointerType === 'touch' ? 18 : 11;
    const inX = timeToCanvasX(fx.trimStart, rect.width);
    const outX = timeToCanvasX(fx.trimEnd > fx.trimStart ? fx.trimEnd : duration, rect.width);
    const dIn = Math.abs(x - inX);
    const dOut = Math.abs(x - outX);
    if (dIn <= hitRadius && dOut <= hitRadius) {
      return dIn <= dOut ? 'trimStart' : 'trimEnd';
    }
    if (dIn <= hitRadius) return 'trimStart';
    if (dOut <= hitRadius) return 'trimEnd';
    return 'seek';
  }

  function applyPointerInteraction(clientX, mode) {
    if (!boundCanvas || !activeBuffer || duration <= 0) return;
    const rect = boundCanvas.getBoundingClientRect();
    const x = clientX - rect.left;
    const sec = canvasXToTime(x, rect.width);

    if (mode === 'trimStart') {
      const maxStart = Math.max(0, (fx.trimEnd || duration) - MIN_TRIM_GAP_SEC);
      fx.trimStart = round3(clamp(sec, 0, maxStart));
      if (playheadSec < fx.trimStart) {
        playheadSec = fx.trimStart;
      }
      drawWaveform();
      emitChange('trim');
    } else if (mode === 'trimEnd') {
      const minEnd = Math.min(duration, fx.trimStart + MIN_TRIM_GAP_SEC);
      fx.trimEnd = round3(clamp(sec, minEnd, duration));
      if (playheadSec > fx.trimEnd) {
        playheadSec = fx.trimEnd;
      }
      drawWaveform();
      emitChange('trim');
    } else if (mode === 'seek') {
      playheadSec = round3(clamp(sec, 0, duration));
      drawWaveform();
      if (isPlaying) {
        startPlaybackAt(playheadSec);
      } else {
        emitChange('seek');
      }
    }
  }

  function unbindWaveformCanvas() {
    if (canvasCleanup) {
      canvasCleanup();
      canvasCleanup = null;
    }
    boundCanvas = null;
    dragMode = null;
    activePointerId = null;
    hoverMode = null;
  }

  // ---------------------------------------------------------------------------
  // Catalog Helpers
  // ---------------------------------------------------------------------------
  function parseCatalogResponse(data) {
    const next = createEmptyCatalog();
    if (!data || typeof data !== 'object') return next;

    // Shape 1: { catalog: { sounds: [...], ... } } or top-level category arrays
    const bucketSource = (data.catalog && typeof data.catalog === 'object') ? data.catalog : data;
    let foundCategorized = false;
    for (let i = 0; i < CATEGORIES.length; i += 1) {
      const cat = CATEGORIES[i];
      if (Array.isArray(bucketSource[cat])) {
        foundCategorized = true;
        for (let j = 0; j < bucketSource[cat].length; j += 1) {
          const item = normalizeClipItem(bucketSource[cat][j], cat);
          if (item) next[cat].push(item);
        }
      }
    }

    // Shape 2: flat array { items: [...] } or { files: [...] }
    const flat = Array.isArray(data.items)
      ? data.items
      : (Array.isArray(data.files) ? data.files : null);
    if (!foundCategorized && flat) {
      for (let i = 0; i < flat.length; i += 1) {
        const item = normalizeClipItem(flat[i], flat[i] && (flat[i].sourceType || flat[i].category));
        if (item && next[item.sourceType]) {
          next[item.sourceType].push(item);
        }
      }
    }

    return next;
  }

  function findClipInCatalog(sourceType, relPath) {
    const cat = normalizeCategory(sourceType);
    const list = catalog[cat] || [];
    for (let i = 0; i < list.length; i += 1) {
      if (list[i].relPath === relPath) return list[i];
    }
    // Fallback search across all categories by exact id or relPath
    const targetId = `${cat}:${relPath}`;
    for (let c = 0; c < CATEGORIES.length; c += 1) {
      const arr = catalog[CATEGORIES[c]];
      for (let j = 0; j < arr.length; j += 1) {
        if (arr[j].id === targetId || arr[j].relPath === relPath) return arr[j];
      }
    }
    return null;
  }

  // ---------------------------------------------------------------------------
  // Public API: window.StudioAudio
  // ---------------------------------------------------------------------------
  const StudioAudio = {
    CATEGORIES: CATEGORIES.slice(),
    TICKS_PER_SECOND,
    DEFAULT_FX,
    PRESETS,

    init(options) {
      const opts = options && typeof options === 'object' ? options : {};
      if (typeof opts.onChange === 'function') {
        this.onChange(opts.onChange);
      }
      if (typeof opts.onMeter === 'function') {
        this.onMeter(opts.onMeter);
      }
      if (opts.canvas) {
        this.bindWaveformCanvas(opts.canvas);
      }
      return this;
    },

    onChange(cb) {
      if (typeof cb !== 'function') return () => {};
      changeListeners.add(cb);
      return () => changeListeners.delete(cb);
    },

    onMeter(cb) {
      if (typeof cb !== 'function') return () => {};
      meterListeners.add(cb);
      return () => meterListeners.delete(cb);
    },

    getState() {
      return {
        activeClip: activeClip ? Object.assign({}, activeClip) : null,
        duration: round3(duration),
        durationTicks: Math.round(duration * TICKS_PER_SECOND),
        playheadSec: round3(playheadSec),
        playheadTicks: Math.round(playheadSec * TICKS_PER_SECOND),
        isPlaying,
        loop,
        bypass,
        isBusy,
        fx: Object.assign({}, fx),
        catalog: {
          sounds: catalog.sounds.slice(),
          voice_en: catalog.voice_en.slice(),
          voice_ru: catalog.voice_ru.slice(),
          workspace: catalog.workspace.slice(),
          exports: catalog.exports.slice()
        },
        presets: Object.keys(PRESETS),
        customPresets: cloneObj(customPresets)
      };
    },

    getCatalog() {
      return this.getState().catalog;
    },

    getAllClips() {
      const out = [];
      for (let i = 0; i < CATEGORIES.length; i += 1) {
        const arr = catalog[CATEGORIES[i]];
        for (let j = 0; j < arr.length; j += 1) out.push(arr[j]);
      }
      return out;
    },

    async refreshCatalog() {
      const res = await fetch('/api/audio/list', {
        method: 'GET',
        cache: 'no-store'
      });
      if (!res.ok) {
        throw new Error(`Failed to load audio catalog (HTTP ${res.status})`);
      }
      const data = await res.json();
      if (data && data.ok === false) {
        throw new Error(data.error || 'Server rejected /api/audio/list');
      }
      catalog = parseCatalogResponse(data);
      emitChange('catalog');
      return this.getCatalog();
    },

    async loadClip(clipInput, options) {
      const opts = options && typeof options === 'object' ? options : {};
      let clip = null;
      if (typeof clipInput === 'string') {
        const idx = clipInput.indexOf(':');
        if (idx > 0) {
          clip = findClipInCatalog(clipInput.slice(0, idx), clipInput.slice(idx + 1));
        }
      } else if (clipInput && typeof clipInput === 'object') {
        clip = normalizeClipItem(clipInput, clipInput.sourceType || clipInput.category);
      }

      if (!clip) {
        throw new Error('Invalid audio clip descriptor');
      }

      this.stop();
      isBusy = true;
      emitChange('loading');

      try {
        const cacheKey = `${clip.url}|${clip.mtime || ''}`;
        let decoded = !opts.forceReload ? bufferCache.get(cacheKey) : null;

        if (!decoded) {
          const res = await fetch(clip.url, { method: 'GET', cache: 'no-store' });
          if (!res.ok) {
            throw new Error(`Failed to fetch clip "${clip.name}" (HTTP ${res.status})`);
          }
          const arrayBuf = await res.arrayBuffer();
          const ctx = ensureAudioContext();
          decoded = await decodeAudioDataCompat(ctx, arrayBuf);
          bufferCache.set(cacheKey, decoded);
        }

        activeClip = clip;
        activeBuffer = decoded;
        duration = decoded.duration || 0;
        waveformPeaks = computeMonoPeaks(decoded, 1600);

        if (opts.preserveTrim) {
          fx = sanitizeFx(fx, duration);
        } else {
          fx.trimStart = 0;
          fx.trimEnd = round3(duration);
        }
        playheadSec = fx.trimStart;
        isBusy = false;

        drawWaveform();
        emitChange('clip_loaded');
        return { clip: Object.assign({}, activeClip), buffer: activeBuffer, duration };
      } catch (err) {
        isBusy = false;
        emitChange('error');
        throw err;
      }
    },

    async uploadFile(file, category) {
      if (!file) {
        throw new Error('No file selected for upload');
      }
      const targetCategory = normalizeCategory(category || 'workspace');
      isBusy = true;
      emitChange('uploading');

      try {
        const dataBase64 = await readFileAsBase64(file);
        const res = await fetch('/api/audio/upload', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            filename: file.name || 'upload.wav',
            dataBase64,
            category: targetCategory
          })
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data.ok === false) {
          throw new Error(data.error || `Audio upload failed (HTTP ${res.status})`);
        }

        await this.refreshCatalog();

        let uploadedClip = null;
        if (data.clip || data.item) {
          uploadedClip = normalizeClipItem(data.clip || data.item, targetCategory);
        } else if (data.relPath) {
          uploadedClip = findClipInCatalog(data.sourceType || data.category || targetCategory, data.relPath) ||
            normalizeClipItem({
              sourceType: data.sourceType || data.category || targetCategory,
              relPath: data.relPath,
              name: data.filename || file.name,
              url: data.url
            }, targetCategory);
        } else if (data.filename) {
          uploadedClip = findClipInCatalog(targetCategory, data.filename);
        }

        isBusy = false;
        if (uploadedClip) {
          await this.loadClip(uploadedClip, { forceReload: true });
        } else {
          emitChange('uploaded');
        }
        return Object.assign({ ok: true, clip: uploadedClip }, data);
      } catch (err) {
        isBusy = false;
        emitChange('error');
        throw err;
      }
    },

    bindWaveformCanvas(canvas) {
      unbindWaveformCanvas();
      if (!canvas) return () => {};
      boundCanvas = canvas;
      try {
        canvas.style.touchAction = 'none';
      } catch (_) {}

      const onPointerDown = (e) => {
        if (!activeBuffer || duration <= 0) return;
        const mode = hitTestCanvas(e.clientX, e.pointerType);
        if (!mode) return;
        dragMode = mode;
        activePointerId = e.pointerId;
        if (typeof canvas.setPointerCapture === 'function') {
          try {
            canvas.setPointerCapture(e.pointerId);
          } catch (_) {}
        }
        applyPointerInteraction(e.clientX, mode);
        e.preventDefault();
      };

      const onPointerMove = (e) => {
        if (dragMode && activePointerId === e.pointerId) {
          applyPointerInteraction(e.clientX, dragMode);
          e.preventDefault();
          return;
        }
        if (!activeBuffer || duration <= 0) return;
        const hit = hitTestCanvas(e.clientX, e.pointerType);
        const nextHover = (hit === 'trimStart' || hit === 'trimEnd') ? hit : null;
        if (nextHover !== hoverMode) {
          hoverMode = nextHover;
          canvas.style.cursor = nextHover ? 'ew-resize' : 'crosshair';
          drawWaveform();
        }
      };

      const endPointer = (e) => {
        if (!dragMode || (activePointerId !== null && e.pointerId !== activePointerId)) return;
        const finishedMode = dragMode;
        dragMode = null;
        activePointerId = null;
        if (typeof canvas.releasePointerCapture === 'function') {
          try {
            canvas.releasePointerCapture(e.pointerId);
          } catch (_) {}
        }
        // If playing and user finished dragging trim, ensure playhead stays in bounds
        if (isPlaying && (finishedMode === 'trimStart' || finishedMode === 'trimEnd')) {
          if (playheadSec < fx.trimStart || playheadSec >= fx.trimEnd) {
            startPlaybackAt(fx.trimStart);
          } else {
            // Re-schedule fade envelope to match updated trim boundaries
            startPlaybackAt(playheadSec);
          }
        }
        drawWaveform();
        emitChange('trim_commit');
      };

      const onPointerLeave = () => {
        if (dragMode) return;
        if (hoverMode !== null) {
          hoverMode = null;
          canvas.style.cursor = 'crosshair';
          drawWaveform();
        }
      };

      canvas.addEventListener('pointerdown', onPointerDown);
      canvas.addEventListener('pointermove', onPointerMove);
      canvas.addEventListener('pointerup', endPointer);
      canvas.addEventListener('pointercancel', endPointer);
      canvas.addEventListener('pointerleave', onPointerLeave);

      let ro = null;
      const onWindowResize = () => drawWaveform();
      if (typeof global.ResizeObserver === 'function') {
        ro = new global.ResizeObserver(() => drawWaveform());
        ro.observe(canvas);
      } else {
        global.addEventListener('resize', onWindowResize);
      }

      canvasCleanup = () => {
        canvas.removeEventListener('pointerdown', onPointerDown);
        canvas.removeEventListener('pointermove', onPointerMove);
        canvas.removeEventListener('pointerup', endPointer);
        canvas.removeEventListener('pointercancel', endPointer);
        canvas.removeEventListener('pointerleave', onPointerLeave);
        if (ro) {
          ro.disconnect();
        } else {
          global.removeEventListener('resize', onWindowResize);
        }
      };

      drawWaveform();
      return unbindWaveformCanvas;
    },

    redrawWaveform() {
      drawWaveform();
    },

    // FX controls
    getFx() {
      return Object.assign({}, fx);
    },

    setFx(patch, options) {
      if (!patch || typeof patch !== 'object') return this.getFx();
      const opts = options && typeof options === 'object' ? options : {};
      const merged = Object.assign({}, fx, patch);
      const touchedManualParam = Object.keys(patch).some(
        (k) => k !== 'preset' && k !== 'trimStart' && k !== 'trimEnd'
      );
      if (touchedManualParam && patch.preset === undefined && !opts.keepPresetName) {
        merged.preset = 'custom';
      }
      fx = sanitizeFx(merged, duration);

      if (activeGraph) {
        applyLiveFxToGraph(activeGraph, false);
      }
      drawWaveform();
      emitChange('fx');
      return this.getFx();
    },

    updateFx(key, value) {
      const patch = {};
      patch[key] = value;
      return this.setFx(patch);
    },

    resetFx() {
      return this.applyPreset('raw');
    },

    applyPreset(name) {
      const key = String(name || 'raw').trim();
      const presetData = PRESETS[key] || customPresets[key];
      if (!presetData) {
        throw new Error(`Unknown audio FX preset: "${key}"`);
      }
      const preservedTrimStart = fx.trimStart;
      const preservedTrimEnd = fx.trimEnd;
      fx = sanitizeFx(
        Object.assign({}, DEFAULT_FX, presetData, {
          preset: key,
          trimStart: preservedTrimStart,
          trimEnd: preservedTrimEnd
        }),
        duration
      );
      if (activeGraph) {
        applyLiveFxToGraph(activeGraph, false);
      }
      drawWaveform();
      emitChange('preset');
      return this.getFx();
    },

    saveCustomPreset(name) {
      const cleanName = String(name || '').trim();
      if (!cleanName) {
        throw new Error('Preset name cannot be empty');
      }
      if (Object.prototype.hasOwnProperty.call(PRESETS, cleanName)) {
        throw new Error(`Cannot overwrite built-in preset "${cleanName}"`);
      }
      const saved = Object.assign({}, fx);
      delete saved.preset;
      delete saved.trimStart;
      delete saved.trimEnd;
      customPresets[cleanName] = saved;
      fx.preset = cleanName;
      emitChange('custom_preset_saved');
      return Object.assign({}, saved);
    },

    deleteCustomPreset(name) {
      const cleanName = String(name || '').trim();
      if (!Object.prototype.hasOwnProperty.call(customPresets, cleanName)) {
        return false;
      }
      delete customPresets[cleanName];
      if (fx.preset === cleanName) {
        fx.preset = 'custom';
      }
      emitChange('custom_preset_deleted');
      return true;
    },

    listPresets() {
      return {
        builtin: Object.keys(PRESETS),
        custom: Object.keys(customPresets)
      };
    },

    // Transport controls
    play(fromSec) {
      if (!activeBuffer) return Promise.resolve(false);
      return startPlaybackAt(fromSec);
    },

    stop() {
      playToken += 1;
      const wasPlaying = isPlaying;
      isPlaying = false;
      teardownGraph();
      stopAnimationLoop();
      playheadSec = clamp(fx.trimStart, 0, duration);
      emitMeter({ peak: 0, rms: 0, db: -96, playing: false });
      drawWaveform();
      if (wasPlaying) {
        emitChange('stop');
      }
    },

    pause() {
      playToken += 1;
      const wasPlaying = isPlaying;
      isPlaying = false;
      teardownGraph();
      stopAnimationLoop();
      emitMeter({ peak: 0, rms: 0, db: -96, playing: false });
      drawWaveform();
      if (wasPlaying) {
        emitChange('pause');
      }
    },

    togglePlay() {
      if (isPlaying) {
        this.stop();
        return Promise.resolve(false);
      }
      return this.play(playheadSec);
    },

    seek(sec) {
      if (!activeBuffer || duration <= 0) return;
      playheadSec = round3(clamp(sec, 0, duration));
      drawWaveform();
      if (isPlaying) {
        startPlaybackAt(playheadSec);
      } else {
        emitChange('seek');
      }
    },

    setLoop(enabled) {
      loop = Boolean(enabled);
      emitChange('loop');
      return loop;
    },

    setBypass(enabled) {
      bypass = Boolean(enabled);
      if (activeGraph) {
        applyLiveFxToGraph(activeGraph, false);
      }
      drawWaveform();
      emitChange('bypass');
      return bypass;
    },

    getMeterData() {
      return readLiveMeter();
    },

    // Server-side FFmpeg Render & Export
    async renderOnServer(options) {
      if (!activeClip) {
        throw new Error('Load an audio clip before rendering on server');
      }
      const opts = options && typeof options === 'object' ? options : {};
      const format = String(opts.format || 'ogg').toLowerCase().replace(/^\./, '');
      const sampleRate = Math.max(8000, Math.min(96000, parseInt(opts.sampleRate, 10) || 44100));
      const channels = parseInt(opts.channels, 10) === 2 ? 2 : 1;
      const saveTo = opts.saveTo === 'exports' ? 'exports' : 'workspace';
      const defaultName = `${stripBaseName(activeClip.name)}_${fx.preset || 'fx'}`;
      const outputName = String(opts.outputName || defaultName).trim() || defaultName;

      isBusy = true;
      emitChange('rendering');

      try {
        const payload = {
          sourceType: activeClip.sourceType,
          relPath: activeClip.relPath,
          outputName,
          format,
          sampleRate,
          channels,
          fx: Object.assign({}, fx),
          saveTo
        };

        const res = await fetch('/api/audio/process', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify(payload)
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data.ok === false) {
          throw new Error(data.error || `Server audio render failed (HTTP ${res.status})`);
        }

        // Invalidate cache if same URL was overwritten
        if (data.url) {
          for (const key of Array.from(bufferCache.keys())) {
            if (key.startsWith(`${data.url}|`)) {
              bufferCache.delete(key);
            }
          }
        }

        await this.refreshCatalog();
        isBusy = false;
        emitChange('rendered');
        return Object.assign({ ok: true }, data);
      } catch (err) {
        isBusy = false;
        emitChange('error');
        throw err;
      }
    },

    // State Serialization
    exportState() {
      return {
        activeClip: activeClip
          ? {
              sourceType: activeClip.sourceType,
              relPath: activeClip.relPath,
              name: activeClip.name,
              url: activeClip.url
            }
          : null,
        fx: Object.assign({}, fx),
        loop: Boolean(loop),
        bypass: Boolean(bypass),
        customPresets: cloneObj(customPresets)
      };
    },

    async importState(state) {
      if (!state || typeof state !== 'object') return false;

      this.stop();
      customPresets = (state.customPresets && typeof state.customPresets === 'object')
        ? cloneObj(state.customPresets)
        : {};
      loop = Boolean(state.loop);
      bypass = Boolean(state.bypass);
      fx = sanitizeFx(state.fx || DEFAULT_FX, duration);

      emitChange('state_imported');

      if (state.activeClip && state.activeClip.relPath) {
        const targetType = normalizeCategory(state.activeClip.sourceType || state.activeClip.category);
        const targetRel = state.activeClip.relPath;
        let match = findClipInCatalog(targetType, targetRel);

        if (!match && this.getAllClips().length === 0) {
          try {
            await this.refreshCatalog();
            match = findClipInCatalog(targetType, targetRel);
          } catch (_) {
            match = null;
          }
        }

        if (match) {
          try {
            await this.loadClip(match, { preserveTrim: true });
          } catch (err) {
            if (global.console && global.console.warn) {
              global.console.warn('[StudioAudio] Could not restore active clip:', err);
            }
          }
        }
      } else {
        drawWaveform();
      }
      return true;
    }
  };

  global.StudioAudio = StudioAudio;
})(typeof window !== 'undefined' ? window : globalThis);
