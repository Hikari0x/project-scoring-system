import { promptAction } from '@kit.ArkUI';
import { ApiService } from '../../service/ApiService';
import { AuthStore } from '../../store/AuthStore';
import { HttpError } from '../../service/HttpUtil';
import { ProjectRouteParams, ProjectView } from '../../model/Types';
import { StatusTag } from '../../components/StatusTag';
import { ActionChip } from '../../components/ActionChip';
import { COLOR } from '../../common/Theme';
import { fmtDateTime, toLocalDateTimeStr } from '../../common/Format';

/**
 * 教师工作台（项目管理，全状态可见）。
 * - 操作按状态显示：内部评测 / 开启评分 / 关闭评分 / 运行测试 / 回收环境 / 评分明细；
 * - 开启评分两种方式：不限时（手动关闭才结束）/ 限时（1~720 小时后自动结束，F 冻结公布）；
 * - 下拉刷新 + 请求序号守卫防竞态；401 自动清理登录态回登录页；
 * - 单操作 busy 锁防重复点击；回收/关闭均二次确认。
 */
@Entry
@Component
struct TeacherWorkbenchPage {
  @State projects: ProjectView[] = [];
  @State loading: boolean = false;
  @State error: string = '';
  @State busy: boolean = false;
  /** 开启评分弹层的目标项目（null = 关闭弹层） */
  @State openTarget: ProjectView | null = null;
  /** 限时评分小时数（1~720）：空 = 不限时 */
  @State deadlineHours: string = '';
  @State openError: string = '';

  /** 请求序号：仅最新一次响应允许落地，防止竞态覆盖 */
  private requestSeq: number = 0;

  onPageShow(): void {
    this.load();
  }

  private async load(): Promise<void> {
    const seq: number = ++this.requestSeq;
    this.loading = true;
    this.error = '';
    try {
      const data: ProjectView[] = await ApiService.listProjects();
      if (seq !== this.requestSeq) {
        return;
      }
      this.projects = data;
    } catch (e) {
      if (seq !== this.requestSeq) {
        return;
      }
      if (e instanceof HttpError && e.status === 401) {
        await this.forceLogout();
        return;
      }
      this.error = e instanceof Error ? e.message : '加载失败';
    } finally {
      if (seq === this.requestSeq) {
        this.loading = false;
      }
    }
  }

  private async forceLogout(): Promise<void> {
    await AuthStore.logout();
    this.getUIContext().getRouter().replaceUrl({ url: 'pages/LoginPage' });
  }

  private async confirmLogout(): Promise<void> {
    const result = await promptAction.showDialog({
      title: '退出登录？',
      message: '退出后需重新登录才能管理项目。',
      buttons: [
        { text: '取消', color: COLOR.textLight },
        { text: '退出', color: COLOR.danger }
      ]
    });
    if (result.index === 1) {
      await this.forceLogout();
    }
  }

  /** 危险操作二次确认：返回 true 表示点击了确认按钮 */
  private async confirmDialog(title: string, message: string, okText: string): Promise<boolean> {
    const result = await promptAction.showDialog({
      title: title,
      message: message,
      buttons: [
        { text: '取消', color: COLOR.textLight },
        { text: okText, color: COLOR.danger }
      ]
    });
    return result.index === 1;
  }

  /** 统一操作执行：busy 锁 + 成功提示 + 刷新列表 + 401 处理 */
  private async runAction(task: () => Promise<ProjectView>, successMsg: string): Promise<void> {
    if (this.busy) {
      return;
    }
    this.busy = true;
    try {
      await task();
      if (successMsg) {
        promptAction.showToast({ message: successMsg });
      }
      await this.load();
    } catch (e) {
      if (e instanceof HttpError && e.status === 401) {
        await this.forceLogout();
        return;
      }
      promptAction.showToast({ message: e instanceof Error ? e.message : '操作失败' });
    } finally {
      this.busy = false;
    }
  }

  /** 有源码且已发布（或内置演示）的项目才可运行沙箱，与 Web 端 canRun 对齐 */
  private canRun(item: ProjectView): boolean {
    return item.runnable !== false &&
      (item.status === 'PENDING' || item.status === 'SCORING' ||
        item.status === 'FINISHED' || item.builtin === true);
  }

  private openImport(): void {
    this.getUIContext().getRouter().pushUrl({ url: 'pages/teacher/TeacherImportPage' });
  }

  private openRanking(): void {
    this.getUIContext().getRouter().pushUrl({ url: 'pages/teacher/TeacherRankingPage' });
  }

  private openAccounts(): void {
    this.getUIContext().getRouter().pushUrl({ url: 'pages/teacher/TeacherAccountsPage' });
  }

  private openReview(item: ProjectView): void {
    const params: ProjectRouteParams = { projectId: item.id };
    this.getUIContext().getRouter().pushUrl({ url: 'pages/teacher/TeacherReviewPage', params: params });
  }

  private openScores(item: ProjectView): void {
    const params: ProjectRouteParams = { projectId: item.id };
    this.getUIContext().getRouter().pushUrl({ url: 'pages/teacher/ProjectScoresPage', params: params });
  }

  private askOpen(item: ProjectView): void {
    this.openTarget = item;
    this.deadlineHours = '';
    this.openError = '';
  }

  private async confirmOpen(): Promise<void> {
    const p = this.openTarget;
    if (!p || this.busy) {
      return;
    }
    let deadline = '';
    const hoursText: string = this.deadlineHours.trim();
    if (hoursText) {
      if (!/^\d{1,3}$/.test(hoursText)) {
        this.openError = '小时数需为 1~720 的整数';
        return;
      }
      const hours: number = Number(hoursText);
      if (hours < 1 || hours > 720) {
        this.openError = '小时数需为 1~720 的整数';
        return;
      }
      deadline = toLocalDateTimeStr(new Date(Date.now() + hours * 3600 * 1000));
    }
    this.busy = true;
    this.openError = '';
    try {
      await ApiService.openScoring(p.id, deadline);
      promptAction.showToast({
        message: deadline
          ? `已开启评分，截止 ${deadline.replace('T', ' ').slice(5, 16)}`
          : '已开启评分（不限时）'
      });
      this.openTarget = null;
      await this.load();
    } catch (e) {
      if (e instanceof HttpError && e.status === 401) {
        await this.forceLogout();
        return;
      }
      this.openError = e instanceof Error ? e.message : '开启失败';
    } finally {
      this.busy = false;
    }
  }

  private async askClose(item: ProjectView): Promise<void> {
    const ok: boolean = await this.confirmDialog('关闭评分',
      `确定关闭「${item.title}」的评分吗？关闭后 F 将冻结并公布，同时计算每位评委的准确度，且不可再打分。`,
      '确认关闭');
    if (!ok) {
      return;
    }
    await this.runAction(() => ApiService.closeScoring(item.id), '已关闭评分，F 已冻结并计算学生准确度');
  }

  private async doRun(item: ProjectView): Promise<void> {
    if (this.busy) {
      return;
    }
    this.busy = true;
    try {
      const updated: ProjectView = await ApiService.runProject(item.id);
      promptAction.showToast({
        message: updated.runStatus === 'RUNNING' ? '沙箱已启动，可在 Web 端打开项目' : '沙箱启动中，请稍后刷新'
      });
      await this.load();
    } catch (e) {
      if (e instanceof HttpError && e.status === 401) {
        await this.forceLogout();
        return;
      }
      promptAction.showToast({ message: e instanceof Error ? e.message : '启动失败' });
    } finally {
      this.busy = false;
    }
  }

  private async askStop(item: ProjectView): Promise<void> {
    const ok: boolean = await this.confirmDialog('回收沙箱环境',
      `确定回收「${item.title}」的沙箱环境吗？运行进程将被结束；内置项目的一次性数据库会重置。`,
      '确认回收');
    if (!ok) {
      return;
    }
    await this.runAction(() => ApiService.stopProject(item.id), '沙箱已回收');
  }

  private portText(item: ProjectView): string {
    return item.runPort ? `端口 ${item.runPort}` : '';
  }

  @Builder ProjectCard(item: ProjectView) {
    Column({ space: 8 }) {
      Row({ space: 8 }) {
        Text(item.title)
          .fontSize(16)
          .fontWeight(FontWeight.Medium)
          .fontColor(COLOR.text)
          .layoutWeight(1)
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
        if (item.builtin === true) {
          Text('内置')
            .fontSize(11)
            .fontColor('#6D28D9')
            .backgroundColor('#EDE9FE')
            .padding({ left: 6, right: 6, top: 2, bottom: 2 })
            .borderRadius(4)
        }
        StatusTag({ status: item.status })
      }
      .width('100%')

      if (item.description) {
        Text(item.description)
          .fontSize(13)
          .fontColor(COLOR.textLight)
          .maxLines(2)
      }

      Row({ space: 12 }) {
        Text(`${item.n} 人评分`)
          .fontSize(13)
          .fontColor(COLOR.textLight)
        Text(`F：${item.F === undefined ? '—' : item.F.toFixed(1)}`)
          .fontSize(13)
          .fontColor(COLOR.primary)
        Text(`评测分：${item.reviewScore === undefined ? '—' : item.reviewScore.toFixed(1)}`)
          .fontSize(13)
          .fontColor(COLOR.textLight)
      }
      .width('100%')

      if (item.status === 'SCORING' && item.scoringDeadline) {
        Text(`评分截止：${fmtDateTime(item.scoringDeadline)}（到期自动结束）`)
          .fontSize(13)
          .fontColor(COLOR.textLight)
      }

      if (item.runStatus) {
        Row({ space: 8 }) {
          Text('沙箱：')
            .fontSize(13)
            .fontColor(COLOR.textLight)
          StatusTag({ status: item.runStatus })
          Text(this.portText(item))
            .fontSize(13)
            .fontColor(COLOR.textLight)
        }
        .width('100%')
      }

      Flex({ direction: FlexDirection.Row, wrap: FlexWrap.Wrap }) {
        if (item.status === 'IMPORTED' || item.status === 'IN_REVIEW') {
          ActionChip({
            chipLabel: '内部评测',
            chipEnabled: !this.busy,
            onChipTap: () => { this.openReview(item); }
          })
        }
        if (item.status === 'PENDING' || item.status === 'FINISHED') {
          ActionChip({
            chipLabel: item.status === 'FINISHED' ? '重新开启' : '开启评分',
            chipEnabled: !this.busy,
            onChipTap: () => { this.askOpen(item); }
          })
        }
        if (item.status === 'SCORING') {
          ActionChip({
            chipLabel: '关闭评分',
            chipColor: COLOR.danger,
            chipEnabled: !this.busy,
            onChipTap: () => { this.askClose(item); }
          })
        }
        if (this.canRun(item)) {
          ActionChip({
            chipLabel: item.runStatus === 'STARTING' ? '启动中…' : '运行测试',
            chipEnabled: !this.busy && item.runStatus !== 'STARTING',
            onChipTap: () => { this.doRun(item); }
          })
        }
        if (item.runStatus === 'RUNNING' || item.runStatus === 'STARTING') {
          ActionChip({
            chipLabel: '回收环境',
            chipEnabled: !this.busy,
            onChipTap: () => { this.askStop(item); }
          })
        }
        if (item.status === 'PENDING' || item.status === 'SCORING' || item.status === 'FINISHED') {
          ActionChip({
            chipLabel: '评分明细',
            chipEnabled: !this.busy,
            onChipTap: () => { this.openScores(item); }
          })
        }
      }
      .width('100%')
    }
    .width('100%')
    .padding(14)
    .backgroundColor(COLOR.card)
    .borderRadius(12)
  }

  build() {
    Stack({ alignContent: Alignment.Center }) {
      Column() {
        Row() {
          Text('教师工作台')
            .fontSize(18)
            .fontWeight(FontWeight.Bold)
            .fontColor(COLOR.text)
          Blank()
          Text(AuthStore.currentUser?.username ?? '')
            .fontSize(14)
            .fontColor(COLOR.textLight)
          Text('退出')
            .fontSize(14)
            .fontColor(COLOR.primary)
            .margin({ left: 12 })
            .onClick(() => { this.confirmLogout(); })
        }
        .width('100%')
        .padding({ left: 16, right: 16, top: 12, bottom: 8 })

        Row({ space: 8 }) {
          Button('导入 Git 项目')
            .fontSize(14)
            .height(36)
            .backgroundColor(COLOR.primary)
            .onClick(() => { this.openImport(); })
          Blank()
          ActionChip({ chipLabel: '学生得分', onChipTap: () => { this.openRanking(); } })
          ActionChip({ chipLabel: '教师账号', onChipTap: () => { this.openAccounts(); } })
        }
        .width('100%')
        .padding({ left: 16, right: 16, bottom: 8 })

        Refresh({ refreshing: this.loading }) {
          Column() {
            if (this.loading && this.projects.length === 0) {
              LoadingProgress()
                .width(40)
                .height(40)
                .color(COLOR.primary)
                .layoutWeight(1)
            } else if (this.error && this.projects.length === 0) {
              Column({ space: 12 }) {
                Text(this.error)
                  .fontColor(COLOR.danger)
                  .textAlign(TextAlign.Center)
                Button('重试')
                  .onClick(() => { this.load(); })
              }
              .layoutWeight(1)
              .justifyContent(FlexAlign.Center)
              .width('100%')
            } else if (this.projects.length === 0) {
              Column() {
                Text('暂无项目，点击上方「导入 Git 项目」开始')
                  .fontColor(COLOR.textLight)
              }
              .layoutWeight(1)
              .justifyContent(FlexAlign.Center)
              .width('100%')
            } else {
              List({ space: 12 }) {
                ForEach(this.projects, (item: ProjectView) => {
                  ListItem() {
                    this.ProjectCard(item)
                  }
                }, (item: ProjectView) => item.id.toString())
              }
              .layoutWeight(1)
              .padding({ left: 16, right: 16, bottom: 16 })
            }
          }
          .width('100%')
          .layoutWeight(1)
        }
        .onRefreshing(() => { this.load(); })
        .layoutWeight(1)
      }
      .width('100%')
      .height('100%')
      .backgroundColor(COLOR.bg)

      if (this.openTarget !== null) {
        Column()
          .width('100%')
          .height('100%')
          .backgroundColor('#66000000')
          .onClick(() => {
            this.openTarget = null;
          })
      }
      if (this.openTarget !== null) {
        Column({ space: 12 }) {
          Text(`开启评分：${this.openTarget?.title ?? ''}`)
            .fontSize(16)
            .fontWeight(FontWeight.Bold)
            .fontColor(COLOR.text)
          Text('限时评分到期自动结束（F 冻结公布）；不限时持续进行，由教师手动关闭。')
            .fontSize(13)
            .fontColor(COLOR.textLight)
          Column({ space: 6 }) {
            Text('限时小时数（选填，1~720）')
              .fontSize(13)
              .fontColor(COLOR.textLight)
            TextInput({ placeholder: '如 48；留空 = 不限时' })
              .type(InputType.Number)
              .maxLength(3)
              .onChange((v: string) => {
                this.deadlineHours = v;
                this.openError = '';
              })
          }
          .alignItems(HorizontalAlign.Start)
          .width('100%')

          if (this.openError) {
            Text(this.openError)
              .fontSize(13)
              .fontColor(COLOR.danger)
          }

          Row({ space: 10 }) {
            Button('取消')
              .layoutWeight(1)
              .backgroundColor(COLOR.border)
              .fontColor(COLOR.text)
              .onClick(() => {
                this.openTarget = null;
              })
            Button('确认开启')
              .layoutWeight(1)
              .backgroundColor(COLOR.primary)
              .enabled(!this.busy)
              .onClick(() => { this.confirmOpen(); })
          }
          .width('100%')
        }
        .width('86%')
        .padding(18)
        .backgroundColor(COLOR.card)
        .borderRadius(14)
      }
    }
    .width('100%')
    .height('100%')
  }
}
