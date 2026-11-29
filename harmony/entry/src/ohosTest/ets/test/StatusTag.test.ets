/**
 * 鸿蒙端状态标签测试（Hypium）——与 Web StatusTag.vue 文案逐字对齐。
 * 断言表与 ProjectScore_test/fixtures/consistency-vectors.json 的 statusLabels 同源。
 */
import { describe, it, expect } from '@ohos/hypium';
import { statusMeta } from '../../../main/ets/components/StatusTag';

export default function statusTagTest() {
  describe('HM-STATUS-statusMeta：项目/运行状态标签', () => {
    const cases: [string, string][] = [
      ['IMPORTED', '已导入'],
      ['IN_REVIEW', '评测中'],
      ['AWAITING_REVIEW', '待审核'],
      ['REJECTED', '已驳回'],
      ['PENDING', '待评分'],
      ['SCORING', '评分中'],
      ['FINISHED', '已结束'],
      ['NOT_STARTED', '未运行'],
      ['STARTING', '启动中'],
      ['RUNNING', '运行中'],
      ['STOPPED', '已回收'],
      ['FAILED', '启动失败'],
    ];
    for (const c of cases) {
      it(`TC-CONS-ST-${c[0]} ${c[1]}`, 0, () => {
        expect(statusMeta(c[0]).label).assertEqual(c[1]);
      });
    }
    it('TC-CONS-ST-UNKNOWN 未知状态原样显示', 0, () => {
      expect(statusMeta('WHATEVER').label).assertEqual('WHATEVER');
    });
    it('HM-STATUS-001 状态标签配色非空', 0, () => {
      expect(statusMeta('SCORING').bg.length > 0).assertTrue();
      expect(statusMeta('SCORING').fg.length > 0).assertTrue();
    });
  });
}
