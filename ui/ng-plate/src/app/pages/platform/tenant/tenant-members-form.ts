import { Component, computed, DestroyRef, inject, input, signal } from '@angular/core';
import { HttpClient, httpResource } from '@angular/common/http';
import { FormField, form, required, submit } from '@angular/forms/signals';
import { MessageService, ModalsService } from '@app/plugins';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { delay, tap } from 'rxjs';
import { TenantMember } from './tenant.types';
import { User } from '../users/user.types';
import { environment } from '@envs/env';

@Component({
  selector: 'app-tenant-members',
  imports: [FormField],
  template: `
    <div class="container-fluid">
      <div class="mb-3">
        @if (membersResource.isLoading()) {
          <div class="text-center py-3">
            <div class="spinner-border spinner-border-sm text-secondary" role="status">
              <span class="visually-hidden">Loading...</span>
            </div>
            <span class="ms-2 text-secondary">Loading members...</span>
          </div>
        } @else if (memberRows().length === 0) {
          <div class="text-secondary text-center py-3">This tenant has no members yet</div>
        } @else {
          <div class="list-group list-group-flush">
            @for (row of memberRows(); track row.member.code) {
              <div class="list-group-item d-flex align-items-center px-0">
                <span class="avatar bg-primary-lt me-2">
                  {{ (row.displayName || '?').slice(0, 1) }}
                </span>
                <div class="flex-fill min-w-0">
                  <div class="fw-medium text-truncate">{{ row.displayName }}</div>
                  <div class="text-secondary small text-truncate">
                    @if (row.user) {
                      {{ row.user.username }}
                    } @else {
                      User code: {{ row.member.userCode }}
                    }
                  </div>
                </div>
                @if (row.member.enabled === false) {
                  <span class="badge bg-secondary-lt me-2">Disabled</span>
                }
                <button
                  type="button"
                  class="btn btn-ghost-danger btn-sm"
                  (click)="onRemove(row.member)"
                  [attr.aria-label]="'Remove member ' + row.displayName"
                >
                  Remove
                </button>
              </div>
            }
          </div>
        }
      </div>

      <form novalidate (submit)="$event.preventDefault(); onSubmit()" class="form-wrapper border-top pt-3">
        <div class="mb-3">
          <label class="form-label" for="userCode">Select User *</label>
          @if (usersResource.isLoading()) {
            <div class="text-secondary small">Loading users...</div>
          } @else if (candidates().length === 0) {
            <div class="text-secondary small">All users are already members of this tenant</div>
          }
          <select class="form-select" id="userCode" [formField]="memberForm.userCode">
            <option value="">— Please select —</option>
            @for (u of candidates(); track u.code) {
              <option [value]="u.code">{{ u.name || u.username }} ({{ u.username }})</option>
            }
          </select>
        </div>
        <div class="d-flex">
          <button
            class="btn btn-primary ms-auto"
            type="submit"
            [disabled]="!memberForm().valid() || isSubmitting()"
          >
            Add Member
          </button>
        </div>
      </form>
    </div>
  `,
  styles: [
    `
      :host {
        min-height: 100%;
        min-width: 100%;
      }
    `,
  ],
})
export class TenantMembersForm {
  /** Code of the owning tenant. */
  tenantCode = input.required<string>();
  /** Display name of the owning tenant, used in messages. */
  tenantName = input('');

  private readonly _http = inject(HttpClient);
  private readonly _message = inject(MessageService);
  private readonly _modal = inject(ModalsService);
  private readonly _destroyRef = inject(DestroyRef);

  isSubmitting = signal(false);

  protected readonly membersResource = httpResource<TenantMember[]>(
    () => ({
      url: environment.secApiPath + '/tenants/members/search',
      params: { tenantCode: this.tenantCode(), size: 1000 },
    }),
    { defaultValue: [], debugName: 'tenant-members' },
  );

  /** Candidate users, also used to resolve member display names. */
  protected readonly usersResource = httpResource<User[]>(
    () => ({
      url: environment.secApiPath + '/users/search',
      params: { size: 1000 },
    }),
    { defaultValue: [], debugName: 'tenant-member-users' },
  );

  protected readonly members = computed(() => this.membersResource.value() ?? []);
  protected readonly users = computed(() => this.usersResource.value() ?? []);

  protected readonly userMap = computed(() => {
    const map = new Map<string, User>();
    for (const u of this.users()) {
      if (u.code) {
        map.set(u.code, u);
      }
    }
    return map;
  });

  /** Members enriched with a display name resolved from the user list. */
  protected readonly memberRows = computed(() =>
    this.members().map((member) => {
      const user = member.userCode ? this.userMap().get(member.userCode) : undefined;
      return {
        member,
        user,
        displayName: user?.name || user?.username || member.userCode || '?',
      };
    }),
  );

  /** Users that are not yet members of this tenant. */
  protected readonly candidates = computed(() => {
    const memberCodes = new Set(
      this.members()
        .map((m) => m.userCode)
        .filter((c): c is string => !!c),
    );
    return this.users().filter((u) => u.code && !memberCodes.has(u.code));
  });

  private readonly initialModel = { userCode: '' };
  protected readonly model = signal({ ...this.initialModel });

  protected readonly memberForm = form(this.model, (p) => {
    required(p.userCode, { message: 'Please select a user' });
  });

  async onSubmit() {
    this.isSubmitting.set(true);
    await submit(this.memberForm, {
      action: async () => {
        const payload: TenantMember = {
          tenantCode: this.tenantCode(),
          userCode: this.model().userCode,
          enabled: true,
        };
        this._http
          .post<TenantMember>(environment.secApiPath + '/tenants/members/save', payload)
          .pipe(
            tap(() =>
              this._message.success(`Added user ${this.userName(this.model().userCode)} to the tenant`),
            ),
            delay(800),
            takeUntilDestroyed(this._destroyRef),
          )
          .subscribe(() => {
            this.model.set({ ...this.initialModel });
            this.membersResource.reload();
          });
      },
    });
    this.isSubmitting.set(false);
  }

  protected onRemove(member: TenantMember): void {
    if (member.id == null) {
      return;
    }
    const name = member.userCode
      ? this.userMap().get(member.userCode)?.name ?? member.userCode
      : 'this member';
    this._modal
      .confirm({
        title: 'Remove Member',
        message: `Are you sure you want to remove "${name}" from the tenant?`,
        confirmText: 'Remove',
        danger: true,
      })
      .then((ok) => {
        if (!ok) {
          return;
        }
        this._http
          .delete<void>(environment.secApiPath + '/tenants/members/delete', {
            body: { id: member.id, code: member.code },
          })
          .pipe(
            tap(() => this._message.success('Member removed')),
            delay(600),
            takeUntilDestroyed(this._destroyRef),
          )
          .subscribe(() => this.membersResource.reload());
      });
  }

  private userName(code: string): string {
    const user = this.userMap().get(code);
    return user?.name || user?.username || code;
  }
}
