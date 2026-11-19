import { ApiService } from '../service/ApiService';
import { AuthStore } from '../store/AuthStore';
import {
  ROLE_STUDENT,
  ROLE_TEACHER,
  USERNAME_MAX,
  PASSWORD_MIN,
  PASSWORD_MAX
} from '../common/Constants';
import { COLOR } from '../common/Theme';

/** 身份卡片选项，与 Web 端 Login.vue 的 roles 对齐 */
interface RoleOption {
  value: string;
  label: string;
  icon: string;
  desc: string;
}

/**
 * 登录 / 注册页（版式与 Web 端 Login.vue 对齐）。
 * - 身份选择与后端 LoginRequest.role 对齐：STUDENT / TEACHER；
 * - 前端先做输入校验（账号 ≤20、密码 4~20、注册确认密码一致），无效请求不发网络；
 * - 学生身份下可切换登录 / 注册模式；教师登录后在本页提示"管理功能请在 Web 端使用"；
 * - 学生注册成功即登录。
 */
@Entry
@Component
struct LoginPage {
  @State username: string = '';
  @State password: string = '';
  @State confirm: string = '';
  @State role: string = ROLE_STUDENT;
  @State isRegister: boolean = false;
  @State busy: boolean = false;
  @State error: string = '';
  @State teacherNotice: boolean = false;

  private readonly roleOptions: RoleOption[] = [
    { value: ROLE_TEACHER, label: '教师', icon: '师', desc: '发布项目 · 开启评分 · 查看结果' },
    { value: ROLE_STUDENT, label: '学生', icon: '生', desc: '参与评分 · 查看我的得分' }
  ];

  aboutToAppear(): void {
    this.teacherNotice = AuthStore.isLogin && AuthStore.role === 'teacher';
  }

  // 注意：V1 @Component 中不能定义 getter 访问器（ArkTS 转换会丢弃，存在运行时风险），
  // 一律用普通成员方法。
  private roleTip(): string {
    if (this.isRegister) {
      return '学生注册新账号';
    }
    return this.role === ROLE_TEACHER ? '教师登录' : '学生登录';
  }

  private submitText(): string {
    if (this.busy) {
      return this.isRegister ? '注册中…' : '登录中…';
    }
    if (this.isRegister) {
      return '学生注册';
    }
    return this.role === ROLE_TEACHER ? '教师登录' : '学生登录';
  }

  private usernamePlaceholder(): string {
    return this.role === ROLE_TEACHER ? '教师账号' : '学生账号';
  }

  /** 前端校验：返回错误文案，空串表示通过。与后端校验规则保持一致。 */
  private validate(): string {
    const name: string = this.username.trim();
    if (!name) {
      return '请输入账号';
    }
    if (name.length > USERNAME_MAX) {
      return `账号最多 ${USERNAME_MAX} 个字符`;
    }
    if (!this.password) {
      return '请输入密码';
    }
    if (this.password.length < PASSWORD_MIN || this.password.length > PASSWORD_MAX) {
      return `密码长度需为 ${PASSWORD_MIN}~${PASSWORD_MAX} 个字符`;
    }
    if (this.isRegister && this.password !== this.confirm) {
      return '两次输入的密码不一致';
    }
    return '';
  }

  private chooseRole(value: string): void {
    if (this.busy || this.role === value) {
      return;
    }
    this.role = value;
    this.isRegister = false;
    this.confirm = '';
    this.error = '';
  }

  private switchMode(): void {
    this.isRegister = !this.isRegister;
    this.confirm = '';
    this.error = '';
  }

  private async submit(): Promise<void> {
    if (this.busy) {
      return;
    }
    const check: string = this.validate();
    if (check) {
      this.error = check;
      return;
    }
    this.busy = true;
    this.error = '';
    try {
      const name: string = this.username.trim();
      const resp = this.isRegister
        ? await ApiService.register(name, this.password)
        : await ApiService.login(name, this.password, this.role);
      await AuthStore.saveLogin(resp);
      if (!this.isRegister && (resp.user.role || '').toLowerCase() === ROLE_TEACHER.toLowerCase()) {
        this.teacherNotice = true;
        return;
      }
      this.getUIContext().getRouter().replaceUrl({ url: 'pages/ProjectListPage' });
    } catch (e) {
      this.error = e instanceof Error ? e.message : (this.isRegister ? '注册失败' : '登录失败');
    } finally {
      this.busy = false;
    }
  }

  private async logout(): Promise<void> {
    await AuthStore.logout();
    this.teacherNotice = false;
  }

  build() {
    Column({ space: 16 }) {
      Text('项目评分系统')
        .fontSize(28)
        .fontWeight(FontWeight.Bold)
        .fontColor(COLOR.text)
      Text('高校项目评分 · 教师 / 学生双入口')
        .fontSize(14)
        .fontColor(COLOR.textLight)

      if (this.teacherNotice) {
        Column({ space: 12 }) {
          Text('管理功能请在 Web 端使用')
            .fontSize(16)
            .fontColor(COLOR.text)
          Text('项目发布、内部评测、结果查看与教师账号管理均在网页端完成。')
            .fontSize(13)
            .fontColor(COLOR.textLight)
            .textAlign(TextAlign.Center)
          Button('退出登录')
            .onClick(() => { this.logout(); })
        }
      } else {
        Row({ space: 10 }) {
          ForEach(this.roleOptions, (option: RoleOption) => {
            this.roleCard(option.value, option.label, option.icon, option.desc)
          }, (option: RoleOption) => option.value)
        }
        .width('100%')

        Text(this.roleTip())
          .fontSize(13)
          .fontColor(COLOR.textLight)

        Column({ space: 6 }) {
          Text('账号')
            .fontSize(13)
            .fontColor(COLOR.textLight)
          TextInput({ placeholder: this.usernamePlaceholder() })
            .type(InputType.Normal)
            .maxLength(USERNAME_MAX)
            .onChange((v: string) => {
              this.username = v;
              this.error = '';
            })
          Text('最多 20 个字符')
            .fontSize(12)
            .fontColor(COLOR.textLight)
        }
        .alignItems(HorizontalAlign.Start)
        .width('100%')

        Column({ space: 6 }) {
          Text('密码')
            .fontSize(13)
            .fontColor(COLOR.textLight)
          TextInput({ placeholder: '密码' })
            .type(InputType.Password)
            .maxLength(PASSWORD_MAX)
            .onChange((v: string) => {
              this.password = v;
              this.error = '';
            })
          Text('4~20 个字符')
            .fontSize(12)
            .fontColor(COLOR.textLight)
        }
        .alignItems(HorizontalAlign.Start)
        .width('100%')

        if (this.isRegister) {
          Column({ space: 6 }) {
            Text('确认密码')
              .fontSize(13)
              .fontColor(COLOR.textLight)
            TextInput({ placeholder: '再次输入密码' })
              .type(InputType.Password)
              .maxLength(PASSWORD_MAX)
              .onChange((v: string) => {
                this.confirm = v;
                this.error = '';
              })
          }
          .alignItems(HorizontalAlign.Start)
          .width('100%')
        }

        if (this.error) {
          Text(this.error)
            .fontSize(13)
            .fontColor(COLOR.danger)
        }

        Button(this.submitText())
          .width('100%')
          .enabled(!this.busy)
          .onClick(() => { this.submit(); })

        if (this.role === ROLE_STUDENT) {
          Text(this.isRegister ? '已有账号？返回登录' : '还没有学生账号？立即注册')
            .fontSize(13)
            .fontColor(COLOR.primary)
            .onClick(() => { this.switchMode(); })
        } else {
          Text('教师账号由已有教师创建，如需开通请联系任课教师')
            .fontSize(13)
            .fontColor(COLOR.textLight)
            .textAlign(TextAlign.Center)
        }

        Text('体验账号：教师 lht / 123456；学生 demo01 ~ demo10 / 123456')
          .fontSize(12)
          .fontColor(COLOR.textLight)
          .textAlign(TextAlign.Center)
      }
    }
    .width('100%')
    .height('100%')
    .padding(24)
    .justifyContent(FlexAlign.Center)
  }

  @Builder roleCard(value: string, label: string, icon: string, desc: string) {
    Column({ space: 2 }) {
      Row() {
        Text(icon)
          .width(26)
          .height(26)
          .borderRadius(13)
          .backgroundColor(COLOR.primary)
          .fontColor('#FFFFFF')
          .fontSize(13)
          .textAlign(TextAlign.Center)
      }
      Text(label)
        .fontSize(15)
        .fontWeight(FontWeight.Medium)
        .fontColor(COLOR.text)
      Text(desc)
        .fontSize(11)
        .fontColor(COLOR.textLight)
    }
    .layoutWeight(1)
    .alignItems(HorizontalAlign.Start)
    .padding(12)
    .borderRadius(10)
    .border({ width: this.role === value ? 2 : 1, color: this.role === value ? COLOR.primary : COLOR.border })
    .backgroundColor(this.role === value ? COLOR.primarySoft : COLOR.card)
    .enabled(!this.busy)
    .onClick(() => { this.chooseRole(value); })
  }
}
