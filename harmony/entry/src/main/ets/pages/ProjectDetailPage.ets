import { webview } from '@kit.ArkWeb';
import { promptAction } from '@kit.ArkUI';
import { API_BASE } from '../config/ApiConfig';
import { ApiService } from '../service/ApiService';
import { AuthStore } from '../store/AuthStore';
import { HttpError } from '../service/HttpUtil';
import { LoadGuard, errText, isUnauthorized } from '../common/PageLoad';
import { ProjectRouteParams, ProjectView, TemplateItemView } from '../model/Types';
import { PageHeader } from '../components/PageHeader';
import { StatusTag } from '../components/StatusTag';
import { ActionChip } from '../components/ActionChip';
import { COLOR } from '../common/Theme';
import { fmtDateTime, fHintOf, fmtScore, canShowScoreEntry } from '../common/Format';

/**
 * 项目详情页（学生端）。
 * - 评分材料分层展示（v1.12 口径）：在线运行（Web 组件内嵌沙箱）/ 演示链接 / README / 维度与 F；
 * - 不可运行项目（runnable=false，如移动端/桌面源码）提示用 README 与演示材料评分；
 * - 沙箱启动/回收与打分解耦：单操作 busy 锁，回收二次确认；
 * - 401（登录过期）自动清理登录态并回登录页。
 */
@Entry
@Component
struct ProjectDetailPage {
  @State projectId: number = 0;
  @State project: ProjectView | null = null;
  @State loading: boolean = false;
  @State error: string = '';
  @State busy: boolean = false;
  @State readme: string = '';
  @State readmeError: string = '';
  @State readmeLoading: boolean = false;
  @State showReadme: boolean = false;
  /** false = 详情信息态；true = Web 内嵌态（沙箱在线项目 / 演示链接） */
  @State webMode: boolean = false;
  @State webSrc: string = 'about:blank';
  @State webTitle: string = '';

  private guard: LoadGuard = new LoadGuard();
  private webCtrl: webview.WebviewController = new webview.WebviewController();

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
      this.loadReadme();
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

  /** README 评分材料：404 视为无 README 的正常分支，不按错误弹层处理 */
  private async loadReadme(): Promise<void> {
    this.readmeLoading = true;
    this.readme = '';
    this.readmeError = '';
    try {
      const text: string = await ApiService.getProjectReadme(this.projectId);
      this.readme = text;
    } catch (e) {
      if (e instanceof HttpError && e.status === 404) {
        this.readmeError = '该项目没有 README';
      } else if (!isUnauthorized(e)) {
        this.readmeError = errText(e, 'README 加载失败');
      }
    } finally {
      this.readmeLoading = false;
    }
  }

  private async forceLogout(): Promise<void> {
    await AuthStore.logout();
    this.getUIContext().getRouter().replaceUrl({ url: 'pages/LoginPage' });
  }

  private canRun(): boolean {
    const p = this.project;
    return p !== null && p.runnable !== false;
  }

  /** 启动沙箱：成功后直接进入 Web 内嵌态浏览在线项目 */
  private async doRun(): Promise<void> {
    const p = this.project;
    if (!p || this.busy) {
      return;
    }
    this.busy = true;
    try {
      const updated: ProjectView = await ApiService.runProject(p.id);
      this.project = updated;
      if (updated.runStatus === 'RUNNING') {
        promptAction.showToast({ message: '沙箱已启动' });
        this.openSandbox();
      } else {
        promptAction.showToast({ message: '沙箱启动中，请稍后刷新查看' });
      }
    } catch (e) {
      if (isUnauthorized(e)) {
        await this.forceLogout();
        return;
      }
      promptAction.showToast({ message: errText(e, '启动失败') });
    } finally {
      this.busy = false;
    }
  }

  private async askStop(): Promise<void> {
    const p = this.project;
    if (!p || this.busy) {
      return;
    }
    const result = await promptAction.showDialog({
      title: '回收沙箱环境',
      message: `确定回收「${p.title}」的沙箱环境吗？运行中的进程将被结束。`,
      buttons: [
        { text: '取消', color: COLOR.textLight },
        { text: '确认回收', color: COLOR.danger }
      ]
    });
    if (result.index !== 1) {
      return;
    }
    this.busy = true;
    try {
      const updated: ProjectView = await ApiService.stopProject(p.id);
      this.project = updated;
      if (this.webMode) {
        this.webMode = false;
        this.webSrc = 'about:blank';
      }
      promptAction.showToast({ message: '沙箱已回收' });
    } catch (e) {
      if (isUnauthorized(e)) {
        await this.forceLogout();
        return;
      }
      promptAction.showToast({ message: errText(e, '回收失败') });
    } finally {
      this.busy = false;
    }
  }

  /** Web 内嵌态打开沙箱在线项目（沙箱代理公开放行，无需 token） */
  private openSandbox(): void {
    const p = this.project;
    if (!p) {
      return;
    }
    this.webTitle = '在线项目';
    this.webSrc = `${API_BASE}/api/projects/${p.id}/run/`;
    this.webMode = true;
  }

  /** Web 内嵌态打开演示链接（不可运行项目的核心评分材料） */
  private openDemo(): void {
    const p = this.project;
    if (!p || !p.demoUrl) {
      return;
    }
    this.webTitle = '项目演示';
    this.webSrc = p.demoUrl;
    this.webMode = true;
  }

  /** Web 内嵌态打开远程仓库（Git 项目在线运行由远程仓库承担，本地仅评分；内置项目无 https 地址不展示） */
  private openRepo(): void {
    const p = this.project;
    if (!p || !p.repoUrl || !/^https?:\/\//.test(p.repoUrl)) {
      return;
    }
    this.webTitle = '远程仓库';
    this.webSrc = p.repoUrl;
    this.webMode = true;
  }

  private goScore(): void {
    const params: ProjectRouteParams = { projectId: this.projectId };
    this.getUIContext().getRouter().pushUrl({ url: 'pages/ScorePage', params: params });
  }

  /** F 后状态提示：复用 Format.fHintOf（与列表页 / Web 端同源） */
  private fHint(): string {
    const p = this.project;
    return p ? fHintOf(p.status, p.F !== undefined) : '';
  }

  private portText(): string {
    const p = this.project;
    return p && p.runPort ? `端口 ${p.runPort}` : '';
  }

  @Builder InfoMeta() {
    if (this.project !== null) {
      Column({ space: 8 }) {
        Flex({ direction: FlexDirection.Row, wrap: FlexWrap.Wrap }) {
          Text(`${this.project.n} 人评分`)
            .fontSize(13)
            .fontColor(COLOR.textLight)
            .margin({ right: 12 })
          Text(`发布者：${this.project.publisherName ?? '—'}`)
            .fontSize(13)
            .fontColor(COLOR.textLight)
        }
        .width('100%')

        Flex({ direction: FlexDirection.Row, wrap: FlexWrap.Wrap }) {
          Text('项目最终成绩 F：')
            .fontSize(14)
            .fontColor(COLOR.textLight)
            .margin({ right: 8 })
          Text(fmtScore(this.project.F))
            .fontSize(18)
            .fontWeight(FontWeight.Bold)
            .fontColor(COLOR.primary)
            .margin({ right: 8 })
          Text(this.fHint())
            .fontSize(13)
            .fontColor(COLOR.textLight)
        }
        .width('100%')

        if (this.project.scoringDeadline) {
          Text(`评分截止：${fmtDateTime(this.project.scoringDeadline)}`)
            .fontSize(13)
            .fontColor(COLOR.textLight)
        }

        if (this.project.runStatus) {
          Row({ space: 8 }) {
            Text('沙箱：')
              .fontSize(13)
              .fontColor(COLOR.textLight)
            StatusTag({ status: this.project.runStatus })
            Text(this.portText())
              .fontSize(13)
              .fontColor(COLOR.textLight)
          }
          .width('100%')
        }
      }
      .width('100%')
    }
  }

  @Builder DimCard() {
    if (this.project !== null && this.project.templateItems && this.project.templateItems.length > 0) {
      Column({ space: 10 }) {
        Text('评分维度与权重')
          .fontSize(15)
          .fontWeight(FontWeight.Medium)
          .fontColor(COLOR.text)
          .width('100%')
        ForEach(this.project.templateItems, (dim: TemplateItemView) => {
          Row({ space: 8 }) {
            Text(dim.dimensionName)
              .fontSize(14)
              .fontColor(COLOR.text)
              .layoutWeight(1)
            Text(`权重 ${dim.weight}%`)
              .fontSize(13)
              .fontColor(COLOR.textLight)
          }
          .width('100%')
        }, (dim: TemplateItemView) => dim.id.toString())
      }
      .width('100%')
      .padding(14)
      .backgroundColor(COLOR.card)
      .borderRadius(12)
    }
  }

  @Builder ActionRow() {
    if (this.project !== null) {
      Flex({ direction: FlexDirection.Row, wrap: FlexWrap.Wrap }) {
        if (this.canRun()) {
          ActionChip({
            chipLabel: this.project.runStatus === 'RUNNING' ? '打开在线项目' : '运行测试',
            chipEnabled: !this.busy && this.project.runStatus !== 'STARTING',
            onChipTap: () => {
              if (this.project && this.project.runStatus === 'RUNNING') {
                this.openSandbox();
              } else {
                this.doRun();
              }
            }
          })
        }
        if (this.project.runStatus === 'RUNNING' || this.project.runStatus === 'STARTING') {
          ActionChip({
            chipLabel: '回收环境',
            chipColor: COLOR.danger,
            chipEnabled: !this.busy,
            onChipTap: () => { this.askStop(); }
          })
        }
        if (this.project.demoUrl) {
          ActionChip({
            chipLabel: '观看演示 ↗',
            onChipTap: () => { this.openDemo(); }
          })
        }
        if (this.project.repoUrl !== undefined && /^https?:\/\//.test(this.project.repoUrl)) {
          ActionChip({
            chipLabel: '远程仓库 ↗',
            onChipTap: () => { this.openRepo(); }
          })
        }
        if (canShowScoreEntry(this.project.status, this.project.publisherId, AuthStore.currentUser?.id)) {
          ActionChip({
            chipLabel: '前往打分',
            chipColor: COLOR.success,
            chipEnabled: !this.busy,
            onChipTap: () => { this.goScore(); }
          })
        } else if (this.project.status === 'SCORING') {
          Text('自己发布的项目不能自评')
            .fontSize(12)
            .fontColor(COLOR.textLight)
        }
      }
      .width('100%')
    }
  }

  @Builder ReadmeCard() {
    Column({ space: 10 }) {
      Row() {
        Text('项目 README（评分材料）')
          .fontSize(15)
          .fontWeight(FontWeight.Medium)
          .fontColor(COLOR.text)
          .layoutWeight(1)
        Text(this.showReadme ? '收起' : '展开')
          .fontSize(13)
          .fontColor(COLOR.primary)
          .onClick(() => {
            this.showReadme = !this.showReadme;
          })
      }
      .width('100%')

      if (this.readmeLoading) {
        Text('加载中…')
          .fontSize(13)
          .fontColor(COLOR.textLight)
      } else if (this.readmeError !== '') {
        Text(this.readmeError)
          .fontSize(13)
          .fontColor(COLOR.textLight)
      } else if (this.showReadme) {
        Scroll() {
          Text(this.readme)
            .fontSize(13)
            .fontColor(COLOR.text)
            .lineHeight(20)
        }
        .width('100%')
        .height(280)
        .align(Alignment.Top)
        .scrollBar(BarState.Auto)
      } else {
        Text('Markdown 原文，展开查看项目说明与使用方式')
          .fontSize(13)
          .fontColor(COLOR.textLight)
      }
    }
    .width('100%')
    .padding(14)
    .backgroundColor(COLOR.card)
    .borderRadius(12)
  }

  build() {
    Column() {
      PageHeader({
        pageTitle: this.webMode ? this.webTitle : '项目详情',
        onGoBack: () => {
          if (this.webMode) {
            this.webMode = false;
            this.webSrc = 'about:blank';
          } else {
            this.getUIContext().getRouter().back();
          }
        }
      })

      if (this.webMode) {
        Column({ space: 8 }) {
          Text(this.webSrc)
            .fontSize(11)
            .fontColor(COLOR.textLight)
            .maxLines(1)
            .textOverflow({ overflow: TextOverflow.Ellipsis })
            .width('100%')
          Web({ src: this.webSrc, controller: this.webCtrl })
            .layoutWeight(1)
            .width('100%')
        }
        .width('100%')
        .height('100%')
        .padding({ left: 12, right: 12, bottom: 12 })
      } else if (this.loading && this.project === null) {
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
                    .fontSize(18)
                    .fontWeight(FontWeight.Bold)
                    .fontColor(COLOR.text)
                    .layoutWeight(1)
                  StatusTag({ status: this.project.status })
                }
                .width('100%')

                if (this.project.description) {
                  Text(this.project.description)
                    .fontSize(14)
                    .fontColor(COLOR.textLight)
                    .width('100%')
                }

                this.InfoMeta()
                this.ActionRow()

                if (!this.canRun()) {
                  Text('本地暂不提供运行容器——Git 项目请通过「远程仓库」在线浏览与运行，并结合项目 README 评分。')
                    .fontSize(13)
                    .fontColor(COLOR.warning)
                    .width('100%')
                }
              }
              .width('100%')
              .padding(14)
              .backgroundColor(COLOR.card)
              .borderRadius(12)

              this.DimCard()
              this.ReadmeCard()
            }
          }
          .width('100%')
          .padding({ left: 16, right: 16, top: 4, bottom: 24 })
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
