import { HttpClient, HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { form, FormField, maxLength, required, submit } from '@angular/forms/signals';
import { Router, RouterLink } from '@angular/router';
import { TokenService, UserService } from '@app/core';
import { LocaleSwitcher } from '@app/layout/locale-switcher';
import { ThemeSwitcher } from '@app/layout/theme-switcher';
import { Authentication } from '@app/types';
import { tap } from 'rxjs';

@Component({
  selector: 'app-auth-lock',
  imports: [FormField, RouterLink, ThemeSwitcher, LocaleSwitcher],
  templateUrl: './auth-lock.html',
  styleUrl: './auth-lock.scss',
})
export class AuthLock {
  private readonly _tokenSer = inject(TokenService);
  private readonly _userSer = inject(UserService);
  private readonly _http = inject(HttpClient);
  private readonly _router = inject(Router);

  protected readonly displayName = computed(() => this._userSer.displayName());
  protected readonly initial = computed(() => this._userSer.initial());
  protected readonly unlocking = signal(false);
  protected readonly errorMessage = signal('');

  protected readonly lockModel = signal({ password: '' });

  protected readonly lockForm = form(this.lockModel, (p) => {
    required(p.password, { message: $localize`:@@authLock.passwordRequired:请输入密码` });
    maxLength(p.password, 64, { message: $localize`:@@authLock.passwordMaxLength:密码不能超过 64 个字符` });
  });

  protected readonly passwordError = computed(() => {
    const field = this.lockForm.password();
    if (!field.invalid() || !(field.dirty() || field.touched())) return '';
    const [first] = field.errors() as Array<{ message?: unknown }>;
    return typeof first?.message === 'string' ? first.message : '';
  });

  constructor() {
    // Lock screen only applies to a signed-in account; otherwise go to sign-in.
    if (!this._tokenSer.authenticationToken()) {
      void this._router.navigate([this._tokenSer.loginUrl]);
    }
  }

  async onSubmit() {
    if (this.unlocking()) {
      return;
    }
    this.errorMessage.set('');
    await submit(this.lockForm, {
      action: async () => {
        const username =
          this._tokenSer.current()?.details?.attributes?.username ||
          this._tokenSer.current()?.details?.name ||
          '';
        if (!username) {
          void this._router.navigate([this._tokenSer.loginUrl]);
          return;
        }
        this.unlocking.set(true);
        this.unlock(username, this.lockModel().password).subscribe({
          next: (authentication) => {
            this._tokenSer.login(authentication);
            this.unlocking.set(false);
            void this._router.navigate([this._tokenSer.redirectUrl]);
          },
          error: (error) => {
            this.unlocking.set(false);
            this.errorMessage.set(this.errorOf(error));
          },
        });
      },
    });
  }

  protected switchAccount(): void {
    this._tokenSer.logout();
  }

  private unlock(username: string, password: string) {
    const bytes = new TextEncoder().encode(`${username}:${password}`);
    let binary = '';
    for (const byte of bytes) {
      binary += String.fromCharCode(byte);
    }
    const headers = new HttpHeaders({ authorization: 'Basic ' + btoa(binary) });
    return this._http
      .get<Authentication>('/sec/oauth2/login', { headers })
      .pipe(tap((authentication) => this._tokenSer.login(authentication)));
  }

  private errorOf(error: unknown): string {
    const status = error instanceof HttpErrorResponse ? error.status : 401;
    if (status === 0) {
      return $localize`:@@authLock.networkError:无法连接服务器，请检查网络后重试`;
    }
    if (status === 401 || status === 403) {
      return $localize`:@@authLock.invalidPassword:密码错误，请重试`;
    }
    return $localize`:@@authLock.unlockFailed:解锁失败，请稍后重试`;
  }
}
