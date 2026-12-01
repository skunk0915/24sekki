#!/usr/bin/env node
/**
 * 外付けHDD負荷を抑えつつ Gradle テスト・APKビルドを実行するスクリプト。
 * - 全プロジェクト共通の順番待ち (~/.claude/bin/disk-queue.mjs) を経由
 * - 中間ビルド出力は内蔵SSD一時領域 (~/.claude/bin/ssd-scratch.mjs) へ退避し完了後即削除
 * - 完成APKのみ android-widget/dist/sekki24-debug.apk へ配置
 */
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const homeDir = os.homedir();
const { withDiskTurn } = await import(pathToFileURL(path.join(homeDir, '.claude/bin/disk-queue.mjs')).href);
const { withSsdScratch, moveToHdd } = await import(pathToFileURL(path.join(homeDir, '.claude/bin/ssd-scratch.mjs')).href);

const tasks = process.argv.slice(2);
const gradleTasks = tasks.length > 0 ? tasks : ['testDebugUnitTest', 'assembleDebug'];

const javaHome = fs.existsSync('/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home')
  ? '/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home'
  : '/opt/homebrew/opt/openjdk@17';
const androidHome = process.env.ANDROID_HOME || path.join(homeDir, 'Library/Android/sdk');

function runCmd(cmd, args, cwd, env) {
  return new Promise((resolve, reject) => {
    const child = spawn(cmd, args, { cwd, env, stdio: 'inherit' });
    child.on('error', reject);
    child.on('close', (code) => {
      if (code === 0) resolve();
      else reject(new Error(`${cmd} ${args.join(' ')} exited with code ${code}`));
    });
  });
}

await withDiskTurn('24sekki android-widget build', async () => {
  await withSsdScratch('24sekki-android-build', async (scratchDir) => {
    const localPropsPath = path.join(__dirname, 'local.properties');
    if (!fs.existsSync(localPropsPath)) {
      fs.writeFileSync(localPropsPath, `sdk.dir=${androidHome}\n`, 'utf8');
    }

    const gradlewPath = path.join(__dirname, 'gradlew');
    const cmd = fs.existsSync(gradlewPath) ? gradlewPath : 'gradle';
    const env = {
      ...process.env,
      JAVA_HOME: javaHome,
      ANDROID_HOME: androidHome,
      ANDROID_SDK_ROOT: androidHome,
      GRADLE_USER_HOME: path.join(homeDir, '.gradle'),
    };

    const args = [
      ...gradleTasks,
      `-PexternalBuildDir=${scratchDir}`,
      '--no-daemon',
    ];

    console.log(`[build-apk] Running: ${cmd} ${args.join(' ')}`);
    await runCmd(cmd, args, __dirname, env);

    const builtApk = path.join(scratchDir, 'app/outputs/apk/debug/app-debug.apk');
    if (fs.existsSync(builtApk)) {
      const distDir = path.join(__dirname, 'dist');
      fs.mkdirSync(distDir, { recursive: true });
      const destApk = path.join(distDir, 'sekki24-debug.apk');
      moveToHdd(builtApk, destApk);
      const stat = fs.statSync(destApk);
      console.log(`[build-apk] APK generated: ${destApk} (${(stat.size / 1024 / 1024).toFixed(2)} MB)`);
    }
  });
});
