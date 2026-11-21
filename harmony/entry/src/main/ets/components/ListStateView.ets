import { COLOR } from '../common/Theme';

/**
 * 列表页统一状态视图：首屏加载 / 错误重试 / 空态 / 内容 四分支。
 * - 首屏（无数据）加载显示 Loading，已有数据时刷新不打断列表；
 * - 首屏错误展示错误文案与「重试」按钮，已有数据时的刷新失败继续展示原内容；
 * - 内容通过尾随闭包传入，闭包内可正常引用页面 @State（状态变化自动刷新）。
 */
@Component
export struct ListStateView {
  @Prop isLoading: boolean = false;
  @Prop errorText: string = '';
  @Prop emptyText: string = '暂无数据';
  @Prop itemCount: number = 0;
  onRetry: () => void = () => {};

  @Builder placeholderBuilder() {
    Column() {
    }
    .width('100%')
    .layoutWeight(1)
  }

  @BuilderParam contentSlot: () => void = this.placeholderBuilder;

  build() {
    Column() {
      if (this.isLoading && this.itemCount === 0) {
        LoadingProgress()
          .width(40)
          .height(40)
          .color(COLOR.primary)
          .layoutWeight(1)
      } else if (this.errorText !== '' && this.itemCount === 0) {
        Column({ space: 12 }) {
          Text(this.errorText)
            .fontColor(COLOR.danger)
            .textAlign(TextAlign.Center)
          Button('重试')
            .onClick(() => {
              this.onRetry();
            })
        }
        .layoutWeight(1)
        .justifyContent(FlexAlign.Center)
        .width('100%')
      } else if (this.itemCount === 0) {
        Column() {
          Text(this.emptyText)
            .fontColor(COLOR.textLight)
        }
        .layoutWeight(1)
        .justifyContent(FlexAlign.Center)
        .width('100%')
      } else {
        this.contentSlot()
      }
    }
    .width('100%')
    .layoutWeight(1)
  }
}
