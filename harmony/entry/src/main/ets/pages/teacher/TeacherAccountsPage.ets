import { promptAction } from '@kit.ArkUI';
import { ApiService } from '../../service/ApiService';
import { AuthStore } from '../../store/AuthStore';
import { RegisterRequest, TeacherAccountView } from '../../model/Types';
import { USERNAME_MAX, PASSWORD_MIN, PASSWORD_MAX } from '../../common/Constants';
import { COLOR } from '../../common/Theme';
import { contentKey, fmtDateTime } from '../../common/Format';
import { LoadGuard, errText, isUnauthorized } from '../../common/PageLoad';
import { PageHeader } from '../../components/PageHeader';
import { ListStateView } from '../../components/ListStateView';

/**
 * 教师账号管理（仅教师）：账号列表 + 创建。
 * 教师账号需先以已有教师登录后创建；学生不能自助注册教师账号。
 */
@Entry
@Component
struct TeacherAccountsPage {
  @State teachers: TeacherAccountView[] = [];
  @State loading: boolean = false;
  @State newName: string = '';
  @State newPwd: string = '';
  @State creating: boolean = false;
  @State error: string = '';

  private guard: LoadGuard = new LoadGuard();

  aboutToAppear(): void {
    this.load();
  }

  private async forceLogout(): Promise<void> {
    await AuthStore.logout();
    this.getUIContext().getRouter().replaceUrl({ url: 'pages/LoginPage' });
  }

  private async load(): Promise<void> {
    const seq: number = this.guard.begin();
    this.loading = true;
    this.error = '';
    try {
      const data: TeacherAccountView[] = await ApiService.listTeachers();
      if (this.guard.isStale(seq)) {
        return;
      }
      this.teachers = data;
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

  /** 前端校验：账号 ≤20、密码 4~20，与后端 RegisterRequest 规则一致 */
  private async doCreate(): Promise<void> {
    if (this.creating) {
      return;
    }
    const name: string = this.newName.trim();
    if (!name) {
      this.error = '请输入教师账号';
      return;
    }
    if (name.length > USERNAME_MAX) {
      this.error = `账号最多 ${USERNAME_MAX} 个字符`;
      return;
    }
    if (!this.newPwd || this.newPwd.length < PASSWORD_MIN || this.newPwd.length > PASSWORD_MAX) {
      this.error = `密码长度需为 ${PASSWORD_MIN}~${PASSWORD_MAX} 个字符`;
      return;
    }
    this.creating = true;
    this.error = '';
    try {
      const req: RegisterRequest = { username: name, password: this.newPwd };
      await ApiService.createTeacher(req);
      promptAction.showToast({ message: '教师账号已创建' });
      this.newName = '';
      this.newPwd = '';
      await this.load();
    } catch (e) {
      if (isUnauthorized(e)) {
        await this.forceLogout();
        return;
      }
      this.error = errText(e, '创建失败');
    } finally {
      this.creating = false;
    }
  }

  build() {
    Column() {
      PageHeader({
        pageTitle: '教师账号管理',
        onGoBack: () => {
          this.getUIContext().getRouter().back();
        }
      })

      Refresh({ refreshing: this.loading }) {
        ListStateView({
          isLoading: this.loading,
          errorText: this.error,
          emptyText: '暂无教师账号',
          itemCount: this.teachers.length,
          onRetry: () => {
            this.load();
          }
        }) {
          List({ space: 10 }) {
            ForEach(this.teachers, (t: TeacherAccountView) => {
              ListItem() {
                Row({ space: 10 }) {
                  Column({ space: 2 }) {
                    Text(t.username)
                      .fontSize(15)
                      .fontWeight(FontWeight.Medium)
                      .fontColor(COLOR.text)
                    if (t.createdAt) {
                      Text(`创建于 ${fmtDateTime(t.createdAt)}`)
                        .fontSize(12)
                        .fontColor(COLOR.textLight)
                    }
                  }
                  .alignItems(HorizontalAlign.Start)
                  .layoutWeight(1)
                  Text('教师')
                    .fontSize(12)
                    .fontColor(COLOR.primary)
                    .backgroundColor(COLOR.primarySoft)
                    .padding({ left: 8, right: 8, top: 3, bottom: 3 })
                    .borderRadius(6)
                }
                .width('100%')
                .padding(14)
                .backgroundColor(COLOR.card)
                .borderRadius(12)
              }
            }, (t: TeacherAccountView) => contentKey(t))
          }
          .layoutWeight(1)
          .padding({ left: 16, right: 16, bottom: 12 })
        }
      }
      .onRefreshing(() => {
        this.load();
      })
      .layoutWeight(1)

      Column({ space: 10 }) {
        Text('创建教师账号')
          .fontSize(14)
          .fontWeight(FontWeight.Medium)
          .fontColor(COLOR.text)
        TextInput({ placeholder: `教师账号（最多 ${USERNAME_MAX} 个字符）` })
          .type(InputType.Normal)
          .maxLength(USERNAME_MAX)
          .onChange((v: string) => {
            this.newName = v;
            this.error = '';
          })
        TextInput({ placeholder: `密码（${PASSWORD_MIN}~${PASSWORD_MAX} 个字符）` })
          .type(InputType.Password)
          .maxLength(PASSWORD_MAX)
          .onChange((v: string) => {
            this.newPwd = v;
            this.error = '';
          })
        if (this.error && this.teachers.length > 0) {
          Text(this.error)
            .fontSize(13)
            .fontColor(COLOR.danger)
            .width('100%')
        }
        Button(this.creating ? '创建中…' : '创建账号')
          .width('100%')
          .backgroundColor(COLOR.primary)
          .enabled(!this.creating)
          .onClick(() => { this.doCreate(); })
      }
      .width('100%')
      .padding({ left: 16, right: 16, top: 8, bottom: 16 })
      .backgroundColor(COLOR.bg)
    }
    .width('100%')
    .height('100%')
    .backgroundColor(COLOR.bg)
  }
}
