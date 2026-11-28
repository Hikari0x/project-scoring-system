/**
 * ohosTest 用例注册入口（Hypium 约定：List.test.ets 汇总所有测试套）。
 * 新增测试文件后，在此 import 并调用其默认导出函数。
 */
import formatTest from './Format.test';
import statusTagTest from './StatusTag.test';

export default function testsuite() {
  formatTest();
  statusTagTest();
}
