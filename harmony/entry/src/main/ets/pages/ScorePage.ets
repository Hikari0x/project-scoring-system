import { promptAction } from '@kit.ArkUI';
import { ApiService } from '../service/ApiService';
import { AuthStore } from '../store/AuthStore';
import { LoadGuard, errText, isUnauthorized } from '../common/PageLoad';
import {
  MyDimensionItem,
  ProjectRouteParams,
  ProjectView,
  ScoreItemRequest,
  ScoreView,
  SubmitScoreRequest,
  TemplateItemView,
  UserProjectRow
} from '../model/Types';
import { PageHeader } from '../components/PageHeader';
import { StatusTag } from '../components/StatusTag';
import { COLOR } from '../common/Theme';
import { parseScoreInput } from '../common/Format';

/** 滑块与输入框的默认分值（未预填时） */
const DEFAULT_SCORE: number = 80;

/**
 * 打分页（学生 / 教师管理员共用）：按项目维度快照逐维度打分（0~100 整数，滑块 + 输入双通道）。
 * 教师/管理员从工作台「参与评分」进入，与 Web 端一致，分数计入 F。
 * - 进入即拉取 my-score 预填（重复提交为更新）；
 * - 仅 SCORING 项目可提交（后端强校验，前端同步禁用）；
 * - 提交前逐项校验 0~100；成功 toast 加权总分并返回；
 * - 401（登录过期）自动清理登录态并回登录页。
 */
@Entry
@Component
struct ScorePage {
  @State projectId: number = 0;
  @State project: ProjectView | null = null;
  @State myRow: UserProjectRow | null = null;
  @State values: number[] = [];
  @State texts: string[] = [];
  @State loading: boolean = false;
  @State error: string = '';
  @State submitting: boolean = false;
  @State formError: string = '';

  private guard: LoadGuard = new LoadGuard();

  aboutToAppear(): void {
    const params = this.getUIContext().getRouter().getParams() as ProjectRouteParams;
    this.projectId = params?.projectId ?? 0;
  }

  onPageShow(): void {
    this.load();
  }

  private async load(): Promise<void> {
    if (this.projectId <= 0) {
      this.error = '项目参数缺失';
      return;
    }
    const seq: number = this.guard.begin();
    this.loading = true;
    this.error = '';
    try {
      const data: ProjectView[] = await ApiService.listProjects();
      if (this.guard.isStale(seq)) {
        return;
      }
      const hit: ProjectView | undefined =
        data.find((p: ProjectView): boolean => p.id === this.projectId);
      if (!hit) {
        this.error = '项目不存在或不可见';
        return;
      }
      this.project = hit;

      let row: UserProjectRow | null = null;
      try {
        row = await ApiService.getMyScoreOfProject(hit.id);
      } catch (e) {
        if (isUnauthorized(e)) {
          await this.forceLogout();
          return;
        }
        // 预填失败不阻断打分，按未打分处理
      }
      if (this.guard.isStale(seq)) {
        return;
      }
      this.myRow = row;

      const dims: TemplateItemView[] = hit.templateItems ?? [];
      const values: number[] = [];
      const texts: string[] = [];
      for (let i = 0; i < dims.length; i++) {
        let v: number = DEFAULT_SCORE;
        const mine: MyDimensionItem | undefined = row && row.items
          ? row.items.find((it: MyDimensionItem): boolean => it.dimensionName === dims[i].dimensionName)
          : undefined;
        if (mine) {
          v = mine.value;
        }
        values.push(v);
        texts.push(`${v}`);
      }
      this.values = values;
      this.texts = texts;
      this.formError = '';
    } catch (e) {
      if (this.guard.isStale(seq)) {
        return;
      }
      if (isUnauthorized(e)) {
        await this.forceLogout();
        return;
      }
      this.error = errText(e, '加载失败');
    } finally {
      if (!this.guard.isStale(seq)) {
        this.loading = false;
      }
    }
  }

  private async forceLogout(): Promise<void> {
    await AuthStore.logout();
    this.getUIContext().getRouter().replaceUrl({ url: 'pages/LoginPage' });
  }

  private canScore(): boolean {
    return this.project !== null && this.project.status === 'SCORING';
  }

  /** 滑块联动：同步数值与输入框文本 */
  private onSliderChange(idx: number, v: number): void {
    this.values[idx] = v;
    this.texts[idx] = `${v}`;
    this.formError = '';
  }

  /** 输入框联动：合法数值（0~100 整数）时同步滑块 */
  private onTextChange(idx: number, v: string): void {
    this.texts[idx] = v;
    const n: number = parseScoreInput(v);
    if (n >= 0) {
      this.values[idx] = n;
    }
    this.formError = '';
  }

  private async submit(): Promise<void> {
    const p = this.project;
    if (!p || this.submitting || !this.canScore()) {
      return;
    }
    const dims: TemplateItemView[] = p.templateItems ?? [];
    const items: ScoreItemRequest[] = [];
    for (let i = 0; i < dims.length; i++) {
      const v: number = parseScoreInput(this.texts[i]);
      if (v < 0) {
        this.formError = `「${dims[i].dimensionName}」需为 0~100 的整数`;
        return;
      }
      const item: ScoreItemRequest = { projectTemplateItemId: dims[i].id, value: v };
      items.push(item);
    }
    if (items.length === 0) {
      this.formError = '该项目没有评分维度';
      return;
    }
    this.submitting = true;
    this.formError = '';
    try {
      const req: SubmitScoreRequest = { projectId: p.id, items: items };
      const sv: ScoreView = await ApiService.submitScore(req);
      promptAction.showToast({
        message: `已提交，我的加权总分 ${sv.totalScore !== undefined ? sv.totalScore.toFixed(1) : '—'}`
      });
      this.getUIContext().getRouter().back();
    } catch (e) {
      if (isUnauthorized(e)) {
        await this.forceLogout();
        return;
      }
      this.formError = errText(e, '提交失败');
    } finally {
      this.submitting = false;
    }
  }

  /** F 提示（已提交者评分中可见实时 F，与列表/详情页口径一致） */
  private fText(): string {
    const row = this.myRow;
    if (row && row.F !== undefined) {
      return row.F.toFixed(1);
    }
    return '—';
  }

  build() {
    Column() {
      PageHeader({ pageTitle: '项目打分', onGoBack: () => { this.getUIContext().getRouter().back(); } })

      if (this.loading && this.project === null) {
        Column() {
          LoadingProgress()
            .width(40)
            .height(40)
            .color(COLOR.primary)
        }
        .width('100%')
        .layoutWeight(1)
        .justifyContent(FlexAlign.Center)
      } else if (this.error !== '' && this.project === null) {
        Column({ space: 12 }) {
          Text(this.error)
            .fontColor(COLOR.danger)
            .textAlign(TextAlign.Center)
          Button('重试')
            .onClick(() => { this.load(); })
        }
        .width('100%')
        .layoutWeight(1)
        .justifyContent(FlexAlign.Center)
      } else {
        Scroll() {
          Column({ space: 12 }) {
            if (this.project !== null) {
              Column({ space: 8 }) {
                Row({ space: 8 }) {
                  Text(this.project.title)
                    .fontSize(17)
                    .fontWeight(FontWeight.Bold)
                    .fontColor(COLOR.text)
                    .layoutWeight(1)
                    .maxLines(1)
                    .textOverflow({ overflow: TextOverflow.Ellipsis })
                  StatusTag({ status: this.project.status })
                }
                .width('100%')

                if (this.myRow !== null && this.myRow.myTotal !== undefined) {
                  Text(`已提交过（加权总分 ${this.myRow.myTotal.toFixed(1)}），本次提交为更新`)
                    .fontSize(13)
                    .fontColor(COLOR.textLight)
                    .width('100%')
                }
                Row({ space: 8 }) {
                  Text(`当前 F：${this.fText()}`)
                    .fontSize(13)
                    .fontColor(COLOR.textLight)
                  Text(this.project.status === 'SCORING' && this.myRow !== null ? '（提交后实时更新）' : '')
                    .fontSize(13)
                    .fontColor(COLOR.textLight)
                }
                .width('100%')

                if (!this.canScore()) {
                  Text('当前项目不在评分中，不可提交打分。')
                    .fontSize(13)
                    .fontColor(COLOR.warning)
                    .width('100%')
                }
              }
              .width('100%')
              .padding(14)
              .backgroundColor(COLOR.card)
              .borderRadius(12)

              ForEach(this.project.templateItems ?? [], (dim: TemplateItemView, idx: number) => {
                Column({ space: 10 }) {
                  Row({ space: 8 }) {
                    Text(dim.dimensionName)
                      .fontSize(15)
                      .fontWeight(FontWeight.Medium)
                      .fontColor(COLOR.text)
                      .layoutWeight(1)
                    Text(`权重 ${dim.weight}%`)
                      .fontSize(13)
                      .fontColor(COLOR.textLight)
                  }
                  .width('100%')

                  Slider({
                    value: this.values[idx] ?? DEFAULT_SCORE,
                    min: 0,
                    max: 100,
                    step: 1,
                    style: SliderStyle.InSet
                  })
                    .selectedColor(COLOR.primary)
                    .trackColor(COLOR.border)
                    .width('100%')
                    .onChange((v: number) => {
                      this.onSliderChange(idx, v);
                    })

                  Row({ space: 8 }) {
                    Text('分值')
                      .fontSize(13)
                      .fontColor(COLOR.textLight)
                    TextInput({ text: this.texts[idx] ?? '' })
                      .type(InputType.Number)
                      .maxLength(3)
                      .height(40)
                      .width(90)
                      .backgroundColor(COLOR.bg)
                      .onChange((v: string) => {
                        this.onTextChange(idx, v);
                      })
                    Text('/ 100')
                      .fontSize(13)
                      .fontColor(COLOR.textLight)
                  }
                  .width('100%')
                }
                .width('100%')
                .padding(14)
                .backgroundColor(COLOR.card)
                .borderRadius(12)
              }, (dim: TemplateItemView) => dim.id.toString())

              if (this.formError !== '') {
                Text(this.formError)
                  .fontSize(13)
                  .fontColor(COLOR.danger)
                  .width('100%')
                  .textAlign(TextAlign.Center)
              }

              Button(this.submitting ? '提交中…' : '提交打分')
                .width('100%')
                .height(44)
                .fontSize(16)
                .backgroundColor(this.canScore() ? COLOR.primary : COLOR.muted)
                .enabled(this.canScore() && !this.submitting)
                .margin({ top: 4, bottom: 24 })
                .onClick(() => { this.submit(); })
            }
          }
          .width('100%')
          .padding({ left: 16, right: 16, top: 4 })
        }
        .layoutWeight(1)
        .width('100%')
        .scrollBar(BarState.Auto)
      }
    }
    .width('100%')
    .height('100%')
    .backgroundColor(COLOR.bg)
  }
}
