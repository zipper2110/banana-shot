import { describe, expect, it } from 'vitest';
import { ARRAY_ATTRIBUTES, ATTRIBUTE_VALUES, ESSENTIAL_ATTRIBUTES, LANGUAGES } from '../src/attributes';
import { COUNTER_KEYS, DETECT_ERROR_KINDS, EXPORT_ERROR_KINDS, DETECT_ERROR_STEPS, DETECT_ESSENTIAL_KEYS, ESSENTIAL_COUNTER_KEYS, MAX_COUNTER_VALUE, REVIEW_KEYS } from '../src/counters';
import { MAX_BODY_BYTES, appVersionText, validateSummary } from '../src/validation';
import { bodyOf, contractArrayAttributes, contractAttributes, contractEssentialAttributes, contractCounterKeys, contractEssentialCounterKeys, invalidSummaries, smokeSummary, summary, validSummaries } from './fixtures';

const accepted = (value: unknown) => 'summary' in validateSummary(value);

describe('counter keys', () => {
  it('are the keys of the contract', () => {
    expect([...COUNTER_KEYS].sort()).toEqual([...contractCounterKeys].sort());
    expect(new Set(contractCounterKeys).size).toBe(contractCounterKeys.length);
  });

  it('have the essential keys of the contract, and each essential key is a counter key', () => {
    expect([...ESSENTIAL_COUNTER_KEYS].sort()).toEqual([...contractEssentialCounterKeys].sort());
    expect([...ESSENTIAL_COUNTER_KEYS].every(key => COUNTER_KEYS.has(key))).toBe(true);
  });

  it('are all in one valid fixture', () => {
    const counts = validSummaries.map(value => Object.keys(value.counters as object).length);
    expect(Math.max(...counts)).toBe(COUNTER_KEYS.size);
  });
});

describe('attributes', () => {
  const v3 = (attributes: unknown, overrides: Record<string, unknown> = {}) =>
    summary({ schema_version: 3, notice_version: 2, attributes, ...overrides });

  const v4 = (attributes: unknown, overrides: Record<string, unknown> = {}) =>
    summary({ schema_version: 4, notice_version: 3, attributes, ...overrides });

  it('are the attributes of the contract', () => {
    expect(ATTRIBUTE_VALUES).toEqual(contractAttributes);
    expect([...ARRAY_ATTRIBUTES].sort()).toEqual([...contractArrayAttributes].sort());
    expect([...ESSENTIAL_ATTRIBUTES].sort()).toEqual([...contractEssentialAttributes].sort());
  });

  it('have one language list for the app language and the Windows language, with "en" and "other"', () => {
    expect(ATTRIBUTE_VALUES.language).toEqual(ATTRIBUTE_VALUES.os_language);
    expect(LANGUAGES).toContain('en');
    expect(LANGUAGES).toContain('es');
    expect(LANGUAGES).toContain('other');
    expect(LANGUAGES.every(code => code === 'other' || /^[a-z]{2}$/.test(code))).toBe(true);
    expect(new Set(LANGUAGES).size).toBe(LANGUAGES.length);
  });

  it('accept the language attributes in an essential summary of schema version 4, and no other attribute', () => {
    for (const key of Object.keys(ATTRIBUTE_VALUES)) {
      const value = ARRAY_ATTRIBUTES.has(key) ? [] : ATTRIBUTE_VALUES[key][0];
      expect(accepted(v4({ [key]: value }, { level: 'essential' }))).toBe(ESSENTIAL_ATTRIBUTES.has(key));
      expect(accepted(v4({ [key]: value }))).toBe(true);
    }
  });

  it('return the language attributes of an essential summary', () => {
    const result = validateSummary(v4({ os_language: 'es', language: 'en' }, { level: 'essential' }));
    expect('summary' in result && result.summary.attributes).toEqual({ language: 'en', os_language: 'es' });
  });

  it('refuse os_language in schema version 3, and all attributes in an essential summary of schema version 3', () => {
    expect(accepted(v3({ os_language: 'es' }))).toBe(false);
    expect(accepted(v3({ language: 'es' }))).toBe(true);
    expect(accepted(v3({ language: 'en' }, { level: 'essential' }))).toBe(false);
  });

  it('are all in one valid fixture, with all values of each array attribute', () => {
    const full = validSummaries.find(value => Object.keys((value.attributes ?? {}) as object).length === Object.keys(ATTRIBUTE_VALUES).length);
    expect(full).toBeDefined();
    for (const key of ARRAY_ATTRIBUTES) expect(((full!.attributes as Record<string, string[]>)[key]).length).toBe(ATTRIBUTE_VALUES[key].length);
  });

  it('accepts table tennis as a sport', () => {
    const result = validateSummary(v3({ sport: ['table_tennis', 'tennis'] }));
    expect('summary' in result && result.summary.attributes).toEqual({ sport: ['tennis', 'table_tennis'] });
  });

  it('returns the array values in the order of the list', () => {
    const result = validateSummary(v3({ sport: ['padel', 'tennis'], theme: 'mid' }));
    expect('summary' in result && result.summary.attributes).toEqual({ theme: 'mid', sport: ['tennis', 'padel'] });
  });

  it('returns no attributes for schema version 2, for an essential summary, and for a summary without them', () => {
    for (const value of [summary(), summary({ schema_version: 3, notice_version: 2 }), summary({ schema_version: 3, notice_version: 2, level: 'essential' })]) {
      const result = validateSummary(value);
      expect('summary' in result && result.summary.attributes).toEqual({});
    }
  });

  it.each(Object.entries(ATTRIBUTE_VALUES).filter(([key]) => !ARRAY_ATTRIBUTES.has(key)))('accepts each value of %s', (key, values) => {
    for (const value of values) expect(accepted(v4({ [key]: value }))).toBe(true);
  });

  it.each(['constructor', '__proto__', 'toString'])('refuses the attribute key "%s"', key => {
    expect(accepted(JSON.parse(`{"schema_version":3,"notice_version":2,"level":"extended","session_id":"00000000-0000-4000-8000-000000000201","os_family":"windows","snapshot":0,"final":false,"duration_s":0,"active_s":0,"counters":{},"attributes":{"${key}":"dark"}}`))).toBe(false);
  });

  it('refuses a theme value of the prototype', () => {
    expect(accepted(v3({ theme: 'constructor' }))).toBe(false);
  });
});

describe('validateSummary with the contract fixtures', () => {
  it.each(validSummaries.map((value, i) => [i, value]))('accepts valid summary %i', (_i, value) => {
    expect(accepted(value)).toBe(true);
  });

  it('accepts the smoke summary', () => {
    expect(accepted(smokeSummary)).toBe(true);
    expect(smokeSummary.app_version).toBe('synthetic-smoke');
  });

  it.each(invalidSummaries.map(invalid => [invalid.name, invalid]))('refuses "%s" with 400', (_name, invalid) => {
    const value = (() => { try { return JSON.parse(bodyOf(invalid)); } catch { return undefined; } })();
    expect(validateSummary(value)).toEqual({ status: 400 });
  });
});

describe('fields', () => {
  it('returns the values of a valid summary', () => {
    const value = summary({ snapshot: 3, final: true, duration_s: 912, active_s: 640, counters: { point_added: 31 } });
    expect(validateSummary(value)).toEqual({ summary: { ...value, app_version: '1.0.0', attributes: {} } });
  });

  it.each([
    ['snapshot', 1_000_000],
    ['duration_s', 604_800],
    ['active_s', 604_800],
  ])('accepts the highest %s', (key, max) => {
    expect(accepted(summary({ [key]: max }))).toBe(true);
    expect(accepted(summary({ [key]: max + 1 }))).toBe(false);
  });

  it('accepts a counter value of 0 and of 1000000', () => {
    expect(accepted(summary({ counters: { point_added: 0, help_opened: 1_000_000 } }))).toBe(true);
  });

  it.each(['windows', 'macos', 'linux', 'other'])('accepts the os family %s', os => {
    expect(accepted(summary({ os_family: os }))).toBe(true);
  });

  it('accepts each essential key in an essential summary of schema version 5, and refuses the other keys', () => {
    const v5 = { schema_version: 5, notice_version: 4 };
    for (const key of COUNTER_KEYS) {
      expect(accepted(summary({ ...v5, level: 'essential', counters: { [key]: 1 } }))).toBe(ESSENTIAL_COUNTER_KEYS.has(key));
      expect(accepted(summary({ ...v5, level: 'extended', counters: { [key]: 1 } }))).toBe(true);
    }
  });

  it('accepts the detection run counts on the essential level only from schema version 5 (A196)', () => {
    expect([...DETECT_ESSENTIAL_KEYS].filter(key => !REVIEW_KEYS.includes(key)).sort()).toEqual(
      ['detect_completed', 'detect_failed', 'detect_started'],
    );
    for (const key of DETECT_ESSENTIAL_KEYS) {
      for (const [schema, notice] of [[2, 1], [3, 2], [4, 3]]) {
        expect(accepted(summary({ schema_version: schema, notice_version: notice, level: 'essential', counters: { [key]: 1 } }))).toBe(false);
        expect(accepted(summary({ schema_version: schema, notice_version: notice, level: 'extended', counters: { [key]: 1 } }))).toBe(true);
      }
    }
    expect(accepted(summary({ schema_version: 5, notice_version: 4, level: 'essential', counters: { detect_rallies: 3 } }))).toBe(false);
    expect(accepted(summary({ schema_version: 4, notice_version: 3, level: 'essential', counters: { session_n_1: 1 } }))).toBe(true);
  });

  it('accepts the kind of an export error only on the extended level, from the closed list', () => {
    const v5 = { schema_version: 5, notice_version: 4 };
    for (const kind of EXPORT_ERROR_KINDS) {
      const counters = { export_failed_videotoolbox: 1, export_fail_ffmpeg_exit: 1, [`export_err_${kind}`]: 1 };
      expect(accepted(summary({ ...v5, level: 'extended', counters }))).toBe(true);
      expect(accepted(summary({ ...v5, level: 'essential', counters: { [`export_err_${kind}`]: 1 } }))).toBe(false);
    }
    for (const key of ['export_err_', 'export_err_match.mp4', 'export_err_No space left on device']) {
      expect(accepted(summary({ ...v5, level: 'extended', counters: { [key]: 1 } }))).toBe(false);
    }
  });

  it('accepts the kind and the step of a detection error only on the extended level, from the closed lists (B-87)', () => {
    const keys = [...DETECT_ERROR_KINDS.map(kind => `detect_err_${kind}`), ...DETECT_ERROR_STEPS.map(step => `detect_err_at_${step}`)];
    expect(new Set(keys).size).toBe(20);
    const v5 = { schema_version: 5, notice_version: 4 };
    for (const key of keys) {
      expect(accepted(summary({ ...v5, level: 'extended', counters: { detect_failed: 1, detect_fail_script: 1, [key]: 1 } }))).toBe(true);
      expect(accepted(summary({ ...v5, level: 'essential', counters: { [key]: 1 } }))).toBe(false);
    }
    for (const key of ['detect_err_', 'detect_err_match.mp4', 'detect_err_at_winners', 'detect_err_start']) {
      expect(accepted(summary({ ...v5, level: 'extended', counters: { [key]: 1 } }))).toBe(false);
    }
  });

  it('accepts the review accuracy keys on the essential level only from schema version 5 (A198)', () => {
    expect(REVIEW_KEYS).toHaveLength(77);
    expect(new Set(REVIEW_KEYS).size).toBe(77);
    for (const key of ['detect_rev_done_beach_tennis_doubles', 'detect_rev_kept_lt50', 'detect_rev_kept_100',
      'detect_rev_serve_98_100', 'detect_rev_back_0', 'detect_rev_added_30p', 'detect_rev_bounds_3_5']) {
      expect(REVIEW_KEYS).toContain(key);
      expect(ESSENTIAL_COUNTER_KEYS.has(key)).toBe(true);
      expect(accepted(summary({ schema_version: 5, notice_version: 4, level: 'essential', counters: { [key]: 1 } }))).toBe(true);
      expect(accepted(summary({ schema_version: 4, notice_version: 3, level: 'essential', counters: { [key]: 1 } }))).toBe(false);
    }
    for (const key of ['detect_rev_kept_91', 'detect_rev_back_30_40', 'detect_rev_done_tennis', 'detect_rev_done_squash_singles']) {
      expect(accepted(summary({ schema_version: 5, notice_version: 4, level: 'extended', counters: { [key]: 1 } }))).toBe(false);
    }
  });

  it('keeps a summary with all counter keys at the largest value 1 KiB below the body limit', () => {
    const counters = Object.fromEntries([...COUNTER_KEYS].map(key => [key, MAX_COUNTER_VALUE]));
    const body = JSON.stringify(summary({ schema_version: 5, notice_version: 4, counters }));
    expect(new TextEncoder().encode(body).length).toBeLessThan(MAX_BODY_BYTES - 1024);
  });

  it('returns the level', () => {
    const result = validateSummary(summary({ level: 'essential' }));
    expect('summary' in result && result.summary.level).toBe('essential');
  });

  it.each(['constructor', '__proto__', 'toString'])('refuses the level "%s"', level => {
    expect(accepted(summary({ level }))).toBe(false);
  });

  it('refuses a counter key of the prototype', () => {
    expect(accepted(JSON.parse('{"schema_version":2,"notice_version":1,"level":"extended","session_id":"00000000-0000-4000-8000-000000000201","os_family":"windows","snapshot":0,"final":false,"duration_s":0,"active_s":0,"counters":{"__proto__":1}}'))).toBe(false);
  });
});

describe('schema version', () => {
  it('gives 410 for a version below the lowest accepted version', () => {
    expect(validateSummary(summary({ schema_version: 1 }), 2)).toEqual({ status: 410 });
    expect(validateSummary({ schema_version: 1, events: [] }, 2)).toEqual({ status: 410 });
  });

  it('gives 410 for a version 1 summary (no level), so that an old app stops sending', () => {
    expect(validateSummary(summary({ schema_version: 1, level: undefined }))).toEqual({ status: 410 });
  });

  it('accepts version 2 with notice version 1, version 3 with notice version 2, version 4 with notice version 3, and version 5 with notice version 4', () => {
    expect(accepted(summary({ schema_version: 2, notice_version: 1 }))).toBe(true);
    expect(accepted(summary({ schema_version: 3, notice_version: 2 }))).toBe(true);
    expect(accepted(summary({ schema_version: 4, notice_version: 3 }))).toBe(true);
    expect(accepted(summary({ schema_version: 5, notice_version: 4 }))).toBe(true);
    expect(accepted(summary({ schema_version: 5, notice_version: 3 }))).toBe(false);
    expect(accepted(summary({ schema_version: 4, notice_version: 4 }))).toBe(false);
    expect(accepted(summary({ schema_version: 2, notice_version: 2 }))).toBe(false);
    expect(accepted(summary({ schema_version: 3, notice_version: 1 }))).toBe(false);
    expect(accepted(summary({ schema_version: 3, notice_version: 3 }))).toBe(false);
    expect(accepted(summary({ schema_version: 4, notice_version: 2 }))).toBe(false);
  });

  it('gives 400 for a version above the current version, 0, or a text', () => {
    expect(validateSummary(summary({ schema_version: 6, notice_version: 4 }))).toEqual({ status: 400 });
    expect(validateSummary(summary({ schema_version: 0 }))).toEqual({ status: 400 });
    expect(validateSummary(summary({ schema_version: '2' }))).toEqual({ status: 400 });
  });
});

describe('app_version', () => {
  it.each([
    ['a release version', '1.2.3', '1.2.3'],
    ['a dev version', '1.0-SNAPSHOT', '1.0-SNAPSHOT'],
    ['an empty string', '', ''],
    ['spaces and other characters', '1.0 beta (build 7) ü/2026', '1.0 beta (build 7) ü/2026'],
    ['a long string', 'x'.repeat(1000), 'x'.repeat(1000)],
    ['an integer', 7, '7'],
    ['a decimal number', 1.5, '1.5'],
    ['true', true, 'true'],
    ['an object', { major: 1 }, '{"major":1}'],
    ['an array', ['1', '0'], '["1","0"]'],
    ['null', null, 'unknown'],
  ])('accepts %s', (_name, value, stored) => {
    const result = validateSummary(summary({ app_version: value }));
    expect('summary' in result && result.summary.app_version).toBe(stored);
  });

  it('accepts a summary without app_version and stores "unknown"', () => {
    const result = validateSummary(summary({ app_version: undefined }));
    expect('summary' in result && result.summary.app_version).toBe('unknown');
  });

  it('does not make other checks less strict', () => {
    expect(accepted(summary({ app_version: undefined, metadata: {} }))).toBe(false);
    expect(accepted(summary({ app_version: 7, session_id: undefined }))).toBe(false);
    expect(accepted(summary({ app_version: 7, os_family: 'beos' }))).toBe(false);
  });
});

describe('appVersionText', () => {
  it('keeps a string, writes other values as JSON, and gives "unknown" for no value', () => {
    expect(appVersionText('1.0.0')).toBe('1.0.0');
    expect(appVersionText(0)).toBe('0');
    expect(appVersionText(false)).toBe('false');
    expect(appVersionText(undefined)).toBe('unknown');
    expect(appVersionText(null)).toBe('unknown');
  });
});
