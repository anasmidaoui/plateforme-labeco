import { Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';

/** Racine de la console d'administration. */
@Component({
  selector: 'app-root',
  imports: [RouterOutlet],
  template: '<router-outlet />',
})
export class AdminApp {}
