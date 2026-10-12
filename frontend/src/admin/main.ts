import { bootstrapApplication } from '@angular/platform-browser';

import { AdminApp } from './app';
import { appConfig } from './app.config';

bootstrapApplication(AdminApp, appConfig).catch((err) => console.error(err));
