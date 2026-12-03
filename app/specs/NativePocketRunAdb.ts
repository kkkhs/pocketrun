import type { TurboModule } from 'react-native';
import { TurboModuleRegistry } from 'react-native';

export type AdbStatus = {
  connected: boolean;
  busy: boolean;
  port: number;
  uid: number;
};

export type AdbDiscoveryStatus = {
  discovering: boolean;
  pairingServiceActive: boolean;
  pairingHost: string;
  pairingPort: number;
  connectHost: string;
  connectPort: number;
  pairingState: string;
  pairingMessage: string;
  notificationPermissionGranted: boolean;
};

export type BackendInfo = {
  running: boolean;
  uid: number;
  pid: number;
  reply: string;
};

export type DisplayInfo = {
  active: boolean;
  displayId: number;
};

export type ScreenshotInfo = {
  displayId: number;
  width: number;
  height: number;
  frameTimestampNanos: string;
  uri: string;
};

export type UiTreeInfo = {
  displayId: number;
  status: string;
  truncated: boolean;
  nodeCount: number;
  json: string;
};

export interface Spec extends TurboModule {
  pair(port: number, code: string): Promise<void>;
  connect(port: number): Promise<number>;
  pairAuto(code: string): Promise<void>;
  connectAuto(): Promise<number>;
  startDiscovery(): Promise<void>;
  stopDiscovery(): Promise<void>;
  getDiscoveryStatus(): Promise<AdbDiscoveryStatus>;
  startPairingNotification(): Promise<boolean>;
  stopPairingNotification(): Promise<void>;
  probe(): Promise<number>;
  disconnect(): Promise<void>;
  getStatus(): Promise<AdbStatus>;
  startBackend(): Promise<BackendInfo>;
  pingBackend(): Promise<BackendInfo>;
  stopBackend(): Promise<void>;
  getBackendStatus(): Promise<BackendInfo>;
  createDemoDisplay(): Promise<DisplayInfo>;
  getDisplayStatus(): Promise<DisplayInfo>;
  releaseDisplay(): Promise<DisplayInfo>;
  captureScreenshot(expectedDisplayId: number): Promise<ScreenshotInfo>;
  dumpUiTree(expectedDisplayId: number): Promise<UiTreeInfo>;
  injectTap(expectedDisplayId: number, x: number, y: number): Promise<boolean>;
  injectText(expectedDisplayId: number, text: string): Promise<boolean>;
  injectAppTap(expectedDisplayId: number, x: number, y: number): Promise<boolean>;
  injectAppSwipe(
    expectedDisplayId: number,
    x1: number,
    y1: number,
    x2: number,
    y2: number,
    durationMs: number,
  ): Promise<boolean>;
  injectAppText(expectedDisplayId: number, text: string): Promise<boolean>;
  injectAppKey(expectedDisplayId: number, key: string): Promise<boolean>;
}

export default TurboModuleRegistry.get<Spec>('PocketRunAdb');
