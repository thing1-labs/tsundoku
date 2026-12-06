import {inject, Service} from '@angular/core';
import {DynamicDialogRef} from '@openng/optimus-ui/dynamicdialog';

import {DialogLauncherService, DialogSize, DialogStyle} from '../../../shared/services/dialog-launcher.service';

/** Opens the Tsundoku "Combine duplicate authors" dialog (hl-67n.104). */
@Service()
export class CombineAuthorsLauncherService {
  private readonly dialogLauncherService = inject(DialogLauncherService);

  async open(): Promise<DynamicDialogRef | null> {
    return this.dialogLauncherService.launchLazyDialog(async () => {
      const {CombineAuthorsComponent} = await import('./combine-authors.component');
      return this.dialogLauncherService.openDialog(CombineAuthorsComponent, {
        showHeader: false,
        styleClass: `${DialogSize.XL} ${DialogStyle.MINIMAL}`,
      });
    });
  }
}
