import { COLOR } from '../common/Theme';

/**
 * 轻量操作按钮（描边文字块）：教师工作台项目卡片操作区使用。
 * 通过 onChipTap 回调触发操作；busy 期间用 chipEnabled 置灰防重复点击。
 */
@Component
export struct ActionChip {
  chipLabel: string = '';
  chipColor: string = '#2563EB';
  chipEnabled: boolean = true;
  onChipTap: () => void = () => {};

  build() {
    Text(this.chipLabel)
      .fontSize(13)
      .fontColor(this.chipEnabled ? this.chipColor : COLOR.muted)
      .padding({ left: 10, right: 10, top: 5, bottom: 5 })
      .borderRadius(8)
      .border({
        width: 1,
        color: this.chipEnabled ? this.chipColor : COLOR.border
      })
      .margin({ right: 8, bottom: 8 })
      .enabled(this.chipEnabled)
      .onClick(() => { this.onChipTap(); })
  }
}
