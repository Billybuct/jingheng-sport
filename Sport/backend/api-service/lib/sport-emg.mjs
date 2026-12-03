const EMG_KEYS = [
  'version', 'source', 'transport', 'firmware', 'configuredChannels', 'observedFrames',
  'validFrames', 'durationMs', 'gaps', 'interruptions', 'truncated', 'lastFrame', 'metrics',
];
const FRAME_KEYS = [
  'timestamp', 'status', 'quality', 'target', 'watch', 'ratio', 'event', 'movement', 'set',
  'bootId', 'epoch', 'source', 'calibrated', 'simulated',
];
const METRIC_BOUNDS = Object.freeze({
  ratio: [0, 100], difference: [-100, 100], trend: [-100, 1e12], rms: [-100, 1e12],
  asymmetry: [0, 100], coactivation: [0, 100], iemg: [0, 1e12],
});
const METRIC_KEYS = Object.keys(METRIC_BOUNDS);
const REASONS = new Set([
  'no_samples', 'simulated', 'invalid_signal', 'channel_roles_unknown', 'rms_unavailable',
  'raw_emg_required', 'comparison_unavailable', 'capture_limit', 'mixed_context', 'unit_unknown',
]);
const UINT32_MAX = 4_294_967_295;
const SOURCES = new Set(['unknown', 'adc', 'demo', 'mixed']);
const TRANSPORTS = new Set(['none', 'ble', 'wifi_snapshot', 'spp', 'mixed']);

function object(value) {
  if (value === null || typeof value !== 'object' || Array.isArray(value)) return false;
  const prototype = Object.getPrototypeOf(value);
  return prototype === Object.prototype || prototype === null;
}

function exact(value, keys) {
  return object(value) && Object.keys(value).length === keys.length
    && keys.every(key => Object.hasOwn(value, key));
}

function integer(value, min, max) {
  return Number.isSafeInteger(value) && value >= min && value <= max;
}

function finite(value, min, max) {
  return typeof value === 'number' && Number.isFinite(value) && value >= min && value <= max;
}

function ascii(value, max) {
  return typeof value === 'string' && value.length <= max && /^[\x20-\x7e]*$/u.test(value);
}

function validFrame(frame, plan) {
  if (!exact(frame, FRAME_KEYS) || !integer(frame.timestamp, 0, UINT32_MAX)
    || !ascii(frame.status, 32) || !ascii(frame.quality, 32) || !ascii(frame.event, 120)) return false;
  if ((frame.target !== null && !finite(frame.target, 0, UINT32_MAX))
    || (frame.watch !== null && !finite(frame.watch, 0, UINT32_MAX))
    || (frame.ratio !== null && !finite(frame.ratio, 0, 1e12))) return false;
  const dose = typeof frame.movement === 'string' && plan.find(item => item.movement.id === frame.movement);
  if (!dose || !integer(frame.set, 1, dose.sets)) return false;
  return (frame.bootId === null || typeof frame.bootId === 'string' && /^[a-f0-9]{16}$/iu.test(frame.bootId))
    && (frame.epoch === null || integer(frame.epoch, 0, UINT32_MAX))
    && ['unknown', 'adc', 'demo'].includes(frame.source)
    && typeof frame.calibrated === 'boolean' && typeof frame.simulated === 'boolean';
}

function validMetrics(metrics) {
  if (!exact(metrics, METRIC_KEYS)) return false;
  return METRIC_KEYS.every(name => {
    const metric = metrics[name];
    if (!exact(metric, ['value', 'reason'])) return false;
    return metric.value === null ? REASONS.has(metric.reason)
      : metric.reason === null && finite(metric.value, ...METRIC_BOUNDS[name]);
  });
}

/** Structural client-report validation only; never computes or certifies EMG analysis. */
export function isValidSportEmg(emg, plan) {
  if (!exact(emg, EMG_KEYS) || emg.version !== 1 || !SOURCES.has(emg.source)
    || !TRANSPORTS.has(emg.transport)) return false;
  if (emg.firmware !== null && !ascii(emg.firmware, 64)) return false;
  if (emg.configuredChannels !== null && emg.configuredChannels !== 1 && emg.configuredChannels !== 2) return false;
  if (!integer(emg.observedFrames, 0, 1_000_000)
    || !integer(emg.validFrames, 0, emg.observedFrames)
    || !integer(emg.durationMs, 0, emg.observedFrames * 1_000)
    || !integer(emg.gaps, 0, emg.observedFrames)
    || !integer(emg.interruptions, 0, emg.observedFrames)
    || typeof emg.truncated !== 'boolean') return false;
  if (emg.observedFrames === 0 && emg.lastFrame !== null) return false;
  if (emg.source === 'unknown' && emg.validFrames > 0) return false;
  if ((emg.lastFrame !== null && !validFrame(emg.lastFrame, plan)) || !validMetrics(emg.metrics)) return false;
  // Valid acquisition frames alone do not establish RMS, units, channel roles or an analysis method.
  const hasNumericMetric = METRIC_KEYS.some(name => emg.metrics[name].value !== null);
  return !hasNumericMetric || (emg.source === 'adc' && emg.transport !== 'none'
    && emg.validFrames > 0 && emg.configuredChannels === 2 && emg.lastFrame !== null
    && emg.lastFrame.source === 'adc' && emg.lastFrame.calibrated && !emg.lastFrame.simulated);
}
