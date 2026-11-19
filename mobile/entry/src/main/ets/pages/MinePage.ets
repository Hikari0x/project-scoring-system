import { COLOR } from '../common/Theme';

/**
 * 我的得分页（占位）。
 * 下一轮：GET /api/users/me/score 拉取各项目成绩 F 与个人准确度 u、累计准确度。
 */
@Entry
@Component
struct MinePage {
  build() {
    Column({ space: 16 }) {
      Row() {
        Text('← 返回')
          .fontColor(COLOR.primary)
          .onClick(() => this.getUIContext().getRouter().back())
      }
      .width('100%')
      Text('我的得分')
        .fontSize(20)
        .fontWeight(FontWeight.Bold)
        .fontColor(COLOR.text)
      Text('个人成绩与打分准确度将在下一轮接入。')
        .fontSize(14)
        .fontColor(COLOR.textLight)
    }
    .width('100%')
    .height('100%')
    .padding(24)
  }
}
