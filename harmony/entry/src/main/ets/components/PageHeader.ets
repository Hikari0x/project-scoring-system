import { COLOR } from '../common/Theme';

/**
 * 子页面标准页头：返回 + 标题。
 * 主页面（教师工作台 / 项目列表）使用自定义页头，不用本组件。
 */
@Component
export struct PageHeader {
  @Prop pageTitle: string = '';
  onGoBack: () => void = () => {};

  build() {
    Row() {
      Text('← 返回')
        .fontSize(14)
        .fontColor(COLOR.primary)
        .onClick(() => {
          this.onGoBack();
        })
      Blank()
      Text(this.pageTitle)
        .fontSize(16)
        .fontWeight(FontWeight.Bold)
        .fontColor(COLOR.text)
        .maxLines(1)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
    }
    .width('100%')
    .padding({ left: 16, right: 16, top: 12, bottom: 8 })
  }
}
