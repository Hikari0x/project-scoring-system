import { promptAction } from '@kit.ArkUI';
import { ApiService } from '../../service/ApiService';
import { AuthStore } from '../../store/AuthStore';
import { LoadGuard, errText, isUnauthorized } from '../../common/PageLoad';
import { ProjectView } from '../../model/Types';
import { StatusTag } from '../../components/StatusTag';
import { PageHeader } from '../../components/PageHeader';
import { ListStateView } from '../../components/ListStateView';
import { COLOR } from '../../common/Theme';
import { canShowDeleteEntry } from '../../common/Format';

/**
 * 学生「我的项目」（v1.22）：展示本人提交的项目（待审核/已驳回/已发布…），
 * 归属人标注、驳回原因、重新提交与删除（仅本人，后端再校验一次）。
 */
@Entry
@Component
struct MyProjectsPage {
  @State projects: ProjectView[] = [];
  @State loading: boolean = false;
  @State error: string = '';

  private guard: LoadGuard = new LoadGuard();

  private async load(): Promise<void> {
    const seq: number = this.guard.begin();
    this.loading = true;
    this.error = '';
    try {
      const all: ProjectView[] = await ApiService.listProjects();
      const uid: number | undefined = AuthStore.currentUser?.id;
      // 后端已按可见性返回：学生见已发布 + 自己提交的项目；这里按归属人过滤出「我的」
      this.projects = all.filter((p: ProjectView): boolean => p.publisherId === uid);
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

  aboutToAppear(): void {
    this.load();
  }

  private async forceLogout(): Promise<void> {
    await AuthStore.logout();
    this.getUIContext().getRouter().replaceUrl({ url: 'pages/LoginPage' });
  }

  private openSubmit(): void {
    this.getUIContext().getRouter().pushUrl({ url: 'pages/student/StudentSubmitPage' });
  }

  private async doResubmit(p: ProjectView): Promise<void> {
    try {
      await ApiService.resubmitProject(p.id);
      promptAction.showToast({ message: '已重新提交，等待审核' });
      await this.load();
    } catch (e) {
      if (isUnauthorized(e)) {
        await this.forceLogout();
        return;
      }
      promptAction.showToast({ message: errText(e, '重新提交失败') });
    }
  }

  private async confirmDelete(p: ProjectView): Promise<void> {
    const result = await promptAction.showDialog({
      title: '删除项目？',
      message: `确定删除「${p.title}」及其全部评分记录吗？不可恢复。`,
      buttons: [
        { text: '取消', color: COLOR.textLight },
        { text: '删除', color: COLOR.danger }
      ]
    });
    if (result.index !== 1) {
      return;
    }
    try {
      await ApiService.deleteStudentProject(p.id);
      promptAction.showToast({ message: '已删除' });
      await this.load();
    } catch (e) {
      if (isUnauthorized(e)) {
        await this.forceLogout();
        return;
      }
      promptAction.showToast({ message: errText(e, '删除失败') });
    }
  }

  @Builder projectCard(item: ProjectView) {
    Column({ space: 8 }) {
      Row({ space: 8 }) {
        Text(item.title)
          .fontSize(16)
          .fontWeight(FontWeight.Medium)
          .fontColor(COLOR.text)
          .layoutWeight(1)
        StatusTag({ status: item.status })
      }
      .width('100%')

      Text(`归属人：${item.publisherName ?? '—'}`)
        .fontSize(12)
        .fontColor(COLOR.textLight)
        .width('100%')

      if (item.description) {
        Text(item.description)
          .fontSize(13)
          .fontColor(COLOR.textLight)
          .width('100%')
      }

      if (item.status === 'REJECTED' && item.reviewNote) {
        Text(`驳回原因：${item.reviewNote}`)
          .fontSize(13)
          .fontColor(COLOR.danger)
          .width('100%')
      }

      Row({ space: 10 }) {
        if (item.status === 'REJECTED') {
          Button('重新提交')
            .fontSize(13)
            .height(32)
            .onClick(() => { this.doResubmit(item); })
        }
        if (canShowDeleteEntry(item.publisherId, AuthStore.currentUser?.id, false, item.builtin === true)) {
          Button('删除')
            .fontSize(13)
            .height(32)
            .backgroundColor(COLOR.danger)
            .onClick(() => { this.confirmDelete(item); })
        }
      }
      .width('100%')
      .justifyContent(FlexAlign.End)
    }
    .width('100%')
    .padding(14)
    .borderRadius(10)
    .backgroundColor(COLOR.card)
    .border({ width: 1, color: COLOR.border })
  }

  build() {
    Column() {
      PageHeader({
        pageTitle: '我的项目',
        onGoBack: () => {
          this.getUIContext().getRouter().back();
        }
      })

      Row({ space: 8 }) {
        Button('提交我的 Git 项目')
          .fontSize(14)
          .height(36)
          .backgroundColor(COLOR.primary)
          .onClick(() => { this.openSubmit(); })
      }
      .width('100%')
      .padding({ left: 16, right: 16, bottom: 8 })

      Refresh({ refreshing: this.loading }) {
        ListStateView({
          isLoading: this.loading,
          errorText: this.error,
          emptyText: '你还没有提交项目',
          itemCount: this.projects.length,
          onRetry: () => { this.load(); }
        }) {
          List({ space: 12 }) {
            ForEach(this.projects, (item: ProjectView) => {
              ListItem() {
                this.projectCard(item)
              }
            }, (item: ProjectView) => `${item.id}-${item.status}-${item.reviewNote ?? ''}`)
          }
          .width('100%')
        }
      }
      .onRefreshing(() => { this.load(); })
      .layoutWeight(1)
      .width('100%')
    }
    .width('100%')
    .height('100%')
    .backgroundColor(COLOR.bg)
  }
}
