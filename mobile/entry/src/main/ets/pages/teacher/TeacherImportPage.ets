import { promptAction } from '@kit.ArkUI';
import { ApiService } from '../../service/ApiService';
import { AuthStore } from '../../store/AuthStore';
import { HttpError } from '../../service/HttpUtil';
import {
  ImportProjectRequest,
  ProjectView,
  TemplateItemView,
  TemplateView,
  WeightOverride
} from '../../model/Types';
import { COLOR } from '../../common/Theme';
import { parseScoreInput } from '../../common/Format';

/**
 * 导入 Git 项目（仅教师）。
 * - 仓库地址必填；标题/描述选填，留空后端自动获取（仓库名 / README 首段）；
 * - 评分模板必选；权重默认取模板值，可微调，合计必须 100%；
 * - 导入 = 后端 clone → 识别技术栈 → 状态 IMPORTED，成功后返回工作台刷新。
 */
@Entry
@Component
struct TeacherImportPage {
  @State templates: TemplateView[] = [];
  @State loadingTpl: boolean = false;
  @State selectedId: number = 0;
  @State weightInputs: string[] = [];
  @State repoUrl: string = '';
  @State projTitle: string = '';
  @State projDesc: string = '';
  @State importing: boolean = false;
  @State error: string = '';

  aboutToAppear(): void {
    this.loadTemplates();
  }

  private async forceLogout(): Promise<void> {
    await AuthStore.logout();
    this.getUIContext().getRouter().replaceUrl({ url: 'pages/LoginPage' });
  }

  private async loadTemplates(): Promise<void> {
    this.loadingTpl = true;
    try {
      this.templates = await ApiService.getTemplates();
    } catch (e) {
      if (e instanceof HttpError && e.status === 401) {
        await this.forceLogout();
        return;
      }
      this.error = e instanceof Error ? e.message : '模板加载失败';
    } finally {
      this.loadingTpl = false;
    }
  }

  private selectedTemplate(): TemplateView | null {
    const found = this.templates.find((t: TemplateView): boolean => t.id === this.selectedId);
    return found ?? null;
  }

  private templateSummary(t: TemplateView): string {
    return t.items.map((i: TemplateItemView): string => `${i.dimensionName} ${i.weight}%`).join('、');
  }

  private chooseTemplate(t: TemplateView): void {
    this.selectedId = t.id;
    this.weightInputs = t.items.map((i: TemplateItemView): string => String(i.weight));
    this.error = '';
  }

  private weightSum(): number {
    let sum: number = 0;
    for (const s of this.weightInputs) {
      const n: number = parseScoreInput(s);
      sum += n < 0 ? 0 : n;
    }
    return sum;
  }

  private async doImport(): Promise<void> {
    if (this.importing) {
      return;
    }
    const repo: string = this.repoUrl.trim();
    if (!repo) {
      this.error = '请填写 Git 仓库地址';
      return;
    }
    const tpl = this.selectedTemplate();
    if (!tpl) {
      this.error = '请选择评分模板';
      return;
    }
    const overrides: WeightOverride[] = [];
    let sum: number = 0;
    for (let i = 0; i < tpl.items.length; i++) {
      const n: number = parseScoreInput(this.weightInputs[i] ?? '');
      if (n < 0) {
        this.error = '每项权重需为 0~100 的整数';
        return;
      }
      sum += n;
      const w: WeightOverride = { templateItemId: tpl.items[i].id, weight: n };
      overrides.push(w);
    }
    if (sum !== 100) {
      this.error = `权重合计必须等于 100%（当前 ${sum}%）`;
      return;
    }
    this.importing = true;
    this.error = '';
    try {
      const trimmedTitle: string = this.projTitle.trim();
      const trimmedDesc: string = this.projDesc.trim();
      const req: ImportProjectRequest = {
        repoUrl: repo,
        title: trimmedTitle.length > 0 ? trimmedTitle : undefined,
        description: trimmedDesc.length > 0 ? trimmedDesc : undefined,
        templateId: tpl.id,
        weights: overrides
      };
      const created: ProjectView = await ApiService.importProject(req);
      promptAction.showToast({
        message: created.runCommand ? `导入成功（技术栈已识别：${created.runCommand}）` : '导入成功'
      });
      this.getUIContext().getRouter().back();
    } catch (e) {
      if (e instanceof HttpError && e.status === 401) {
        await this.forceLogout();
        return;
      }
      this.error = e instanceof Error ? e.message : '导入失败';
    } finally {
      this.importing = false;
    }
  }

  build() {
    Column() {
      Row() {
        Text('← 返回')
          .fontSize(14)
          .fontColor(COLOR.primary)
          .onClick(() => { this.getUIContext().getRouter().back(); })
        Blank()
        Text('导入 Git 项目')
          .fontSize(16)
          .fontWeight(FontWeight.Bold)
          .fontColor(COLOR.text)
      }
      .width('100%')
      .padding({ left: 16, right: 16, top: 12, bottom: 8 })

      Scroll() {
        Column({ space: 14 }) {
          Text('仅教师可添加 Git 项目；标题 / 描述留空时自动获取仓库名与 README 简介。')
            .fontSize(13)
            .fontColor(COLOR.textLight)
            .width('100%')

          Column({ space: 6 }) {
            Text('Git 仓库地址 *')
              .fontSize(13)
              .fontColor(COLOR.textLight)
            TextInput({ placeholder: 'https://github.com/xxx/yyy.git 或 git@…' })
              .type(InputType.Normal)
              .onChange((v: string) => {
                this.repoUrl = v;
                this.error = '';
              })
          }
          .alignItems(HorizontalAlign.Start)
          .width('100%')

          Column({ space: 6 }) {
            Text('项目标题（选填）')
              .fontSize(13)
              .fontColor(COLOR.textLight)
            TextInput({ placeholder: '留空自动读取仓库名称' })
              .type(InputType.Normal)
              .onChange((v: string) => {
                this.projTitle = v;
              })
          }
          .alignItems(HorizontalAlign.Start)
          .width('100%')

          Column({ space: 6 }) {
            Text('项目描述（选填）')
              .fontSize(13)
              .fontColor(COLOR.textLight)
            TextArea({ placeholder: '留空自动读取仓库 README 简介', text: this.projDesc })
              .height(64)
              .onChange((v: string) => {
                this.projDesc = v;
              })
          }
          .alignItems(HorizontalAlign.Start)
          .width('100%')

          Column({ space: 8 }) {
            Text('评分模板 *')
              .fontSize(13)
              .fontColor(COLOR.textLight)
            if (this.loadingTpl) {
              LoadingProgress()
                .width(24)
                .height(24)
                .color(COLOR.primary)
            } else if (this.templates.length === 0) {
              Text('暂无可用模板')
                .fontSize(13)
                .fontColor(COLOR.textLight)
            } else {
              ForEach(this.templates, (t: TemplateView) => {
                Column({ space: 4 }) {
                  Text(t.name)
                    .fontSize(14)
                    .fontWeight(FontWeight.Medium)
                    .fontColor(COLOR.text)
                  Text(this.templateSummary(t))
                    .fontSize(12)
                    .fontColor(COLOR.textLight)
                }
                .alignItems(HorizontalAlign.Start)
                .width('100%')
                .padding(12)
                .borderRadius(10)
                .border({
                  width: this.selectedId === t.id ? 2 : 1,
                  color: this.selectedId === t.id ? COLOR.primary : COLOR.border
                })
                .backgroundColor(this.selectedId === t.id ? COLOR.primarySoft : COLOR.card)
                .onClick(() => { this.chooseTemplate(t); })
              }, (t: TemplateView) => t.id.toString())
            }
          }
          .alignItems(HorizontalAlign.Start)
          .width('100%')

          if (this.selectedTemplate() !== null) {
            Column({ space: 8 }) {
              Text('维度权重（默认用模板权重，可微调，合计必须 100%）')
                .fontSize(13)
                .fontColor(COLOR.textLight)
              ForEach(this.selectedTemplate()?.items ?? [], (item: TemplateItemView, idx: number) => {
                Row({ space: 10 }) {
                  Text(item.dimensionName)
                    .fontSize(14)
                    .fontColor(COLOR.text)
                    .layoutWeight(1)
                  TextInput({ text: this.weightInputs[idx] ?? '' })
                    .type(InputType.Number)
                    .width(90)
                    .maxLength(3)
                    .onChange((v: string) => {
                      const arr: string[] = this.weightInputs.slice();
                      arr[idx] = v;
                      this.weightInputs = arr;
                    })
                  Text('%')
                    .fontSize(14)
                    .fontColor(COLOR.textLight)
                }
                .width('100%')
              }, (item: TemplateItemView) => item.id.toString())
              Text(`权重合计：${this.weightSum()}%`)
                .fontSize(12)
                .fontColor(this.weightSum() === 100 ? COLOR.success : COLOR.danger)
            }
            .alignItems(HorizontalAlign.Start)
            .width('100%')
          }

          if (this.error) {
            Text(this.error)
              .fontSize(13)
              .fontColor(COLOR.danger)
              .width('100%')
          }

          Button(this.importing ? '克隆中…' : '导入')
            .width('100%')
            .backgroundColor(COLOR.primary)
            .enabled(!this.importing)
            .onClick(() => { this.doImport(); })
        }
        .width('100%')
        .padding({ left: 16, right: 16, bottom: 24 })
      }
      .layoutWeight(1)
      .width('100%')
    }
    .width('100%')
    .height('100%')
    .backgroundColor(COLOR.bg)
  }
}
