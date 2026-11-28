/**
 * 鸿蒙端 P0 纯函数测试（Hypium）。
 * 被测代码：entry/src/main/ets/common/Format.ets
 * 断言向量与 ProjectScore_test/fixtures/consistency-vectors.json 同源；
 * CI 无 SDK 时用 scripts/consistency-check.mjs 做等价的静态核验。
 */
import { describe, it, expect } from '@ohos/hypium';
import {
  pad2, fmtDateTime, toLocalDateTimeStr, contentKey, parseScoreInput, fHintOf, fmtScore,
} from '../../../main/ets/common/Format';

export default function formatTest() {
  describe('HM-FORMAT-parseScoreInput：0~100 整数输入', () => {
    it('TC-EX-SCR-002-01 下限 0 合法', 0, () => {
      expect(parseScoreInput('0')).assertEqual(0);
    });
    it('TC-EX-SCR-002-02 上限 100 合法', 0, () => {
      expect(parseScoreInput('100')).assertEqual(100);
    });
    it('TC-EX-SCR-002-03 前后空格被 trim', 0, () => {
      expect(parseScoreInput(' 85 ')).assertEqual(85);
    });
    it('TC-EX-SCR-002-04 越界 101 拒绝', 0, () => {
      expect(parseScoreInput('101')).assertEqual(-1);
    });
    it('TC-EX-SCR-002-05 负数拒绝', 0, () => {
      expect(parseScoreInput('-1')).assertEqual(-1);
    });
    it('TC-EX-SCR-002-06 小数拒绝', 0, () => {
      expect(parseScoreInput('3.5')).assertEqual(-1);
    });
    it('TC-EX-SCR-002-07 空串拒绝', 0, () => {
      expect(parseScoreInput('')).assertEqual(-1);
    });
    it('TC-EX-SCR-002-08 非数字拒绝', 0, () => {
      expect(parseScoreInput('abc')).assertEqual(-1);
    });
  });

  describe('HM-FORMAT-fHintOf：F 状态提示与 Web 逐字对齐', () => {
    it('TC-CONS-DISP-001 SCORING 无 F', 0, () => {
      expect(fHintOf('SCORING', false)).assertEqual('（评分中，提交打分后可查看实时 F）');
    });
    it('TC-CONS-DISP-002 SCORING 有 F', 0, () => {
      expect(fHintOf('SCORING', true)).assertEqual('（评分中，实时更新）');
    });
    it('TC-CONS-DISP-003 PENDING', 0, () => {
      expect(fHintOf('PENDING', false)).assertEqual('（待开启评分）');
    });
    it('TC-CONS-DISP-004 FINISHED', 0, () => {
      expect(fHintOf('FINISHED', true)).assertEqual('（评分已结束，数值已冻结）');
    });
    it('TC-CONS-DISP-005 未知状态走评分中分支', 0, () => {
      expect(fHintOf('IMPORTED', false)).assertEqual('（评分中，提交打分后可查看实时 F）');
    });
  });

  describe('HM-FORMAT-fmtScore：分值展示口径', () => {
    it('TC-CONS-DISP-006 undefined → —', 0, () => {
      expect(fmtScore(undefined)).assertEqual('—');
    });
    it('TC-CONS-DISP-007 null → —', 0, () => {
      expect(fmtScore(null)).assertEqual('—');
    });
    it('TC-CONS-DISP-008 86.04 → 86.0（1 位小数）', 0, () => {
      expect(fmtScore(86.04)).assertEqual('86.0');
    });
    it('TC-CONS-DISP-009 90 → 90.0', 0, () => {
      expect(fmtScore(90)).assertEqual('90.0');
    });
  });

  describe('HM-FORMAT-时间格式化：后端 LocalDateTime 口径', () => {
    it('HM-FMT-001 fmtDateTime 截到分钟', 0, () => {
      expect(fmtDateTime('2026-11-23T10:30:45.123456')).assertEqual('2026-11-23 10:30');
    });
    it('HM-FMT-002 fmtDateTime 空值', 0, () => {
      expect(fmtDateTime(undefined)).assertEqual('');
    });
    it('HM-FMT-003 pad2 补零', 0, () => {
      expect(pad2(5)).assertEqual('05');
      expect(pad2(12)).assertEqual('12');
    });
    it('HM-FMT-004 toLocalDateTimeStr 格式', 0, () => {
      const d = new Date(2026, 10, 23, 9, 5, 3);
      expect(toLocalDateTimeStr(d)).assertEqual('2026-11-23T09:05:03');
    });
  });

  describe('HM-FORMAT-contentKey：ForEach 键值语义', () => {
    it('HM-FMT-005 相同内容同键', 0, () => {
      expect(contentKey({ id: 1, status: 'SCORING' }))
        .assertEqual(contentKey({ id: 1, status: 'SCORING' }));
    });
    it('HM-FMT-006 字段变化即键值变化', 0, () => {
      expect(contentKey({ id: 1, status: 'SCORING' }))
        .assertNotEqual(contentKey({ id: 1, status: 'FINISHED' }));
    });
  });
}
