import { COLOR } from '../common/Theme';

/**
 * 打分页（占位）。
 * 下一轮：按项目模板渲染维度滑块/数字输入，提交到 POST /api/scores；
 * 进入前拉取 GET /api/projects/{id}/my-score 预填已有评分。
 */
@Entry
@Component
struct ScorePage {
  build() {
    Column({ space: 16 }) {
      Row() {
        Text('← 返回')
          .fontColor(COLOR.primary)
          .onClick(() => this.getUIContext().getRouter().back())
      }
      .width('100%')
      Text('打分')
        .fontSize(20)
        .fontWeight(FontWeight.Bold)
        .fontColor(COLOR.text)
      Text('维度打分表单将在下一轮接入。')
        .fontSize(14)
        .fontColor(COLOR.textLight)
    }
    .width('100%')
    .height('100%')
    .padding(24)
  }
}
