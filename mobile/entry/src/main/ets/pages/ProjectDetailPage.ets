import { ProjectRouteParams } from '../model/Types';
import { COLOR } from '../common/Theme';

/**
 * 项目详情页（占位）。
 * 下一轮：拉取项目详情 + 模板维度，内嵌 Web 组件访问沙箱 /api/projects/{id}/run/，
 * 并提供"前往打分"入口。
 */
@Entry
@Component
struct ProjectDetailPage {
  @State projectId: number = 0;

  aboutToAppear(): void {
    const params = this.getUIContext().getRouter().getParams() as ProjectRouteParams;
    this.projectId = params?.projectId ?? 0;
  }

  build() {
    Column({ space: 16 }) {
      Row() {
        Text('← 返回')
          .fontColor(COLOR.primary)
          .onClick(() => this.getUIContext().getRouter().back())
      }
      .width('100%')

      Text('项目详情')
        .fontSize(20)
        .fontWeight(FontWeight.Bold)
        .fontColor(COLOR.text)
      Text(this.projectId > 0 ? `项目 #${this.projectId}` : '项目参数缺失')
        .fontSize(14)
        .fontColor(COLOR.textLight)
      Text('沙箱运行（Web 组件嵌入）与打分入口将在下一轮接入。')
        .fontSize(14)
        .fontColor(COLOR.textLight)
        .textAlign(TextAlign.Center)
    }
    .width('100%')
    .height('100%')
    .padding(24)
  }
}
