import {Component, inject, signal} from '@angular/core';
import {AbstractControl, FormBuilder, FormGroup, ReactiveFormsModule, ValidationErrors, Validators} from '@angular/forms';
import {Router} from '@angular/router';
import {SetupService} from './setup.service';
import {InputText} from '@openng/optimus-ui/inputtext';
import {Button} from '@openng/optimus-ui/button';
import {Message} from '@openng/optimus-ui/message';
import {passwordMatchValidator} from '../../validators/password-match.validator';
import {TranslocoDirective, TranslocoService} from '@jsverse/transloco';

@Component({
  selector: 'app-setup',
  templateUrl: './setup.component.html',
  styleUrls: ['./setup.component.scss'],
  standalone: true,
  imports: [
    ReactiveFormsModule,
    InputText,
    Button,
    Message,
    TranslocoDirective
  ]
})
export class SetupComponent {
  private readonly fb = inject(FormBuilder);
  private readonly setupService = inject(SetupService);
  private readonly router = inject(Router);
  private readonly t = inject(TranslocoService);
  setupForm: FormGroup;
  readonly loading = signal(false);
  error: string | null = null;
  success = false;

  constructor() {
    this.setupForm = this.fb.group({
      // TSUNDOKU: spaces alone are refused here, as the server does (hl-67n.74)
      name: ['', [Validators.required, notBlank]],
      username: ['', [Validators.required, notBlank]],
      email: ['', [Validators.required, Validators.email]],
      password: ['', [Validators.required, Validators.minLength(8), notBlank]],
      confirmPassword: ['', [Validators.required]],
    }, {validators: [passwordMatchValidator('password', 'confirmPassword')]});
  }

  onSubmit(): void {
    if (this.setupForm.invalid || this.loading()) return; // Tsundoku: a double click sends once (hl-67n.71)

    this.loading.set(true);
    this.error = null;
    // Remove confirm password from the payload, as it does not need to be sent to backend
    const { confirmPassword, ...payload } = this.setupForm.value;
    void confirmPassword;
    this.setupService.createAdmin(payload).subscribe({
      next: () => {
        this.success = true;
        setTimeout(() => this.router.navigate(['/login']), 1500);
      },
      error: (err: unknown) => {
        this.loading.set(false);
        // TSUNDOKU: the server names the fields it refused; show them, not only "Validation error" (hl-67n.74)
        // SAFETY: every field is optional and read with ?., so any shape of error is handled.
        const body = (err as {error?: {message?: string; details?: unknown} | null} | null)?.error;
        const details = body?.details;
        const message: string = body?.message || this.t.translate<string>('shared.setup.toast.createFailedDefault');
        this.error = Array.isArray(details) && details.length ? `${message}: ${details.join('; ')}` : message;
      },
    });
  }
}

/** TSUNDOKU: a value of spaces only counts as missing (hl-67n.74). */
function notBlank(control: AbstractControl): ValidationErrors | null {
  const v: unknown = control.value;
  return typeof v === 'string' && v.length > 0 && v.trim().length === 0 ? {blank: true} : null;
}
