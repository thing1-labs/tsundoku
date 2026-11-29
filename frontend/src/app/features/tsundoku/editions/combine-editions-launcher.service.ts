import {inject, Service} from '@angular/core';
import {DynamicDialogRef} from '@openng/optimus-ui/dynamicdialog';

import {DialogLauncherService, DialogSize, DialogStyle} from '../../../shared/services/dialog-launcher.service';

/** Opens the Tsundoku "Combine editions" dialog for a library. */
@Service()
export class CombineEditionsLauncherService {
  private readonly dialogLauncherService = inject(DialogLauncherService);

  async open(libraryId: number): Promise<DynamicDialogRef | null> {
    return this.dialogLauncherService.launchLazyDialog(async () => {
      const {CombineEditionsComponent} = await import('./combine-editions.component');
      return this.dialogLauncherService.openDialog(CombineEditionsComponent, {
        showHeader: false,
        styleClass: `${DialogSize.XL} ${DialogStyle.MINIMAL}`,
        data: {libraryId},
      });
    });
  }
}
