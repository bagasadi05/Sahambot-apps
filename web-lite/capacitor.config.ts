import type { CapacitorConfig } from '@capacitor/cli';

const config: CapacitorConfig = {
  appId: 'com.aistudio.sahambot.lite',
  appName: 'SahamBot Lite',
  webDir: 'dist',
  server: {
    androidScheme: 'https'
  },
  android: {
    backgroundColor: '#080B10',
    allowMixedContent: false
  }
};

export default config;
