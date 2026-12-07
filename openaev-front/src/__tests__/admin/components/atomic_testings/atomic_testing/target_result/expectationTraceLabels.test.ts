import { describe, expect, it } from 'vitest';

import {
  hasCollectorTraces,
  sharedTraceLink,
  traceMatchTypeLabelKey,
  traceWording,
} from '../../../../../../admin/components/atomic_testings/atomic_testing/target_result/expectationTraceLabels';
import type { InjectExpectationTrace } from '../../../../../../utils/api-types';

describe('expectationTraceLabels', () => {
  describe('Function: traceMatchTypeLabelKey()', () => {
    it.each([
      ['SOURCE_IP', 'Source IP'],
      [undefined, undefined],
    ] as const)('given match type %s, should return %s', (matchType, expected) => {
      // -- ACT & ASSERT --
      expect(traceMatchTypeLabelKey(matchType)).toBe(expected);
    });
  });

  describe('Function: hasCollectorTraces()', () => {
    it.each([
      ['Prevented', true],
      ['Detected', true],
      ['Logged', true],
      ['logged', true],
      ['Not Logged', false],
      ['Not Detected', false],
      ['Success', false],
      [undefined, false],
    ])('given result %s, should return %s', (result, expected) => {
      // -- ACT & ASSERT --
      expect(hasCollectorTraces(result)).toBe(expected);
    });
  });

  describe('Function: traceWording()', () => {
    it('given a Logging expectation, should talk about log events', () => {
      // -- ACT --
      const wording = traceWording('LOGGING');

      // -- ASSERT --
      expect(wording.column).toBe('Log events');
      expect(wording.timeColumn).toBe('Logging time');
    });

    it.each(['DETECTION', 'PREVENTION', undefined])('given expectation type %s, should talk about alerts', (type) => {
      // -- ACT --
      const wording = traceWording(type);

      // -- ASSERT --
      expect(wording.column).toBe('Alerts');
      expect(wording.timeColumn).toBe('Detection time');
    });
  });

  describe('Function: sharedTraceLink()', () => {
    const trace = (link?: string) => ({ inject_expectation_trace_alert_link: link }) as InjectExpectationTrace;
    const SEARCH = 'https://console.example.com/events/search?filter=x';

    it('given several traces with the same link, should return that link', () => {
      // -- ACT & ASSERT --
      expect(sharedTraceLink([trace(SEARCH), trace(SEARCH), trace(SEARCH)])).toBe(SEARCH);
    });

    it.each([
      ['a single trace', [trace(SEARCH)]],
      ['different links', [trace(SEARCH), trace('https://console.example.com/alerts/2')]],
      ['traces without link', [trace(), trace()]],
      ['one trace without link', [trace(SEARCH), trace()]],
      ['no trace', []],
    ])('given %s, should return undefined', (_case, traces) => {
      // -- ACT & ASSERT --
      expect(sharedTraceLink(traces)).toBeUndefined();
    });
  });
});
