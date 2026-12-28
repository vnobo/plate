import { Component, ElementRef, inject, input } from '@angular/core';
import { closeContainingModal } from './modals';

/** Tabler-styled confirmation body; resolves via the `onResult` callback. */
@Component({
  selector: 'app-confirm-dialog',
  template: `
    <div class="text-center py-2">
      <p class="text-secondary mb-3">{{ message() }}</p>
      <div class="btn-list justify-content-center">
        <button type="button" class="btn btn-outline-secondary" (click)="close(false)">
          {{ cancelText() }}
        </button>
        <button
          type="button"
          class="btn"
          [class.btn-danger]="danger()"
          [class.btn-primary]="!danger()"
          (click)="close(true)"
        >
          {{ confirmText() }}
        </button>
      </div>
    </div>
  `,
})
export class ConfirmDialogComponent {
  private readonly _el = inject(ElementRef);
  message = input.required<string>();
  confirmText = input('OK');
  cancelText = input('Cancel');
  danger = input(false);
  /** Resolves the promise returned by `ModalsService.confirm`. */
  onResult = input<(ok: boolean) => void>();

  close(ok: boolean): void {
    this.onResult()?.(ok);
    closeContainingModal(this._el.nativeElement);
  }
}
