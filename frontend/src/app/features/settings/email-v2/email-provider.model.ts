export interface EmailProvider {
  isEditing: boolean;
  id: number;
  userId: number;
  name: string;
  host: string;
  port: number;
  username: string;
  password: string;
  fromAddress: string;
  auth: boolean;
  startTls: boolean;
  defaultProvider: boolean;
  shared: boolean;
  // TSUNDOKU: the server never returns the password, only whether one is set (hl-67n.103.13).
  passwordSet?: boolean;
}
