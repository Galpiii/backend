import exec from 'k6/execution';
import { Trend } from 'k6/metrics';

// 요청이 끝난 시각을 "그 단계(시나리오) 시작 시각으로부터 몇 ms 뒤"로 기록한다.
const stageWindow = new Trend('stage_window_ms', true);

export function markRequestEnd() {
  stageWindow.add(Date.now() - exec.scenario.startTime);
}
