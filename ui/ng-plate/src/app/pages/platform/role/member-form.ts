import { Component, ElementRef, DestroyRef, computed, inject, input, signal } from '@angular/core';
import { HttpClient, httpResource } from '@angular/common/http';
import { FormField, form, required, submit } from '@angular/forms/signals';
import { closeContainingModal, MessageService } from '@app/plugins';
import { outputToObservable, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { delay, tap } from 'rxjs';
import { GroupMember } from './role.types';
import { User } from '../users/user.types';
import { environment } from '@envs/env';

@Component({
  selector: 'app-member-form',
  imports: [FormField],
  template: `
    <div class="container-fluid">
      <form novalidate (submit)="$event.preventDefault(); onSubmit()" class="form-wrapper">
        @if (usersResource.isLoading()) {
          <div class="text-center py-2 text-secondary">Loading users...</div>
        }
        <div class="mb-3">
          <label class="form-label" for="userCode">Select User *</label>
          <select class="form-select" id="userCode" [formField]="memberForm.userCode">
            <option value="">— Please select —</option>
            @for (u of users(); track u.code) {
              <option [value]="u.code">
                {{ u.name || u.username }}<ng-container> ({{ u.username }})</ng-container>
              </option>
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
export class MemberForm {
  /** Code of the owning role */
  groupCode = input.required<string>();

  private readonly _http = inject(HttpClient);
  private readonly _message = inject(MessageService);
  private readonly _destroyRef = inject(DestroyRef);
  private readonly _el = inject(ElementRef);

  isSubmitting = signal(false);

  /** Candidate users (for the dropdown) */
  protected readonly usersResource = httpResource<User[]>(
    () => ({
      url: environment.secApiPath + '/users/search',
      params: { size: 1000 },
    }),
    { defaultValue: [], debugName: 'member-users' },
  );
  protected readonly users = computed(() => this.usersResource.value() ?? []);

  private readonly initialModel = { userCode: '' };
  protected readonly model = signal({ ...this.initialModel });

  protected readonly memberForm = form(this.model, (p) => {
    required(p.userCode, { message: 'Please select a user' });
  });

  async onSubmit() {
    this.isSubmitting.set(true);
    await submit(this.memberForm, {
      action: async () => {
        const payload: GroupMember = {
          groupCode: this.groupCode(),
          userCode: this.model().userCode,
        };
        this._http
          .post<GroupMember>(environment.secApiPath + '/groups/members/save', payload)
          .pipe(
            tap(() =>
              this._message.success(`Added user ${this.userName(this.model().userCode)} to the role`),
            ),
            delay(800),
            takeUntilDestroyed(this._destroyRef),
          )
          .subscribe(() => this.closeModal());
      },
    });
    this.isSubmitting.set(false);
  }

  private userName(code: string): string {
    return this.users().find((u) => u.code === code)?.name ?? code;
  }

  private closeModal() {
    closeContainingModal(this._el.nativeElement);
  }
}
