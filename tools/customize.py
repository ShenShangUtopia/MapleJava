import json,copy,pathlib,re,uuid,sys
root=pathlib.Path(__file__).resolve().parents[1]
if 'applicationId = "io.maplecraft.launcher"' in (root/'FCL/build.gradle.kts').read_text():
 print('Maple customizations already present; no changes made.');sys.exit(0)
asset=root/'FCL/src/main/assets/controllers'
original=json.loads((asset/'00000000.json').read_text())
def preset(rocker,id):
 p=copy.deepcopy(original);p.update(id=id,name='枫叶·基岩式摇杆' if rocker else '枫叶·经典十字键',author='Maple Java contributors / FCL-Team',version='0.1',versionCode=1,description='左侧移动，右侧攻击、使用、跳跃与背包。参考手机操控习惯；发送 Java 键鼠输入。')
 for style in p['buttonStyles']:
  style.update(strokeWidth=4,cornerRadius=260,fillColor=-1275068416,fillColorPressed=-864429933,textSize=13,strokeColor=-8579569)
 p['directionStyles'][0]['styleType']='ROCKER' if rocker else 'BUTTON'
 p['directionStyles'][0]['rockerStyle'].update(bgFillColor=-1275068416,rockerFillColor=-1715077120,bgStrokeWidth=5,rockerStrokeWidth=4)
 group=p['viewGroups'][0];group['name']='手机主操控'
 direction=group['viewData']['directionList'][0];direction['baseInfo'].update(xPosition=45,yPosition=900)
 for k in ['percentageWidth','percentageHeight']: direction['baseInfo'][k]['size']=320
 buttons=group['viewData']['buttonList']; labels={'×':'攻击','■':'跳跃','○':'使用','E':'背包','▼':'潜行','Q':'丢弃','Esc':'菜单','F3':'调试','T':'聊天','Input':'键盘','Enter':'确认','BackSp':'退格'}
 for b in buttons:
  before=b['text'];b['text']=labels.get(before,before)
  if before=='×': b['baseInfo'].update(xPosition=970,yPosition=760)
  if before=='■': b['baseInfo'].update(xPosition=805,yPosition=920)
  if before=='○': b['baseInfo'].update(xPosition=970,yPosition=520)
  if before=='E': b['baseInfo'].update(xPosition=650,yPosition=960)
  if before=='▼': b['baseInfo'].update(xPosition=970,yPosition=970)
  if before in ['Enter','BackSp']: b['baseInfo']['visibilityType']='IN_MENU'
  if before=='F3': b['baseInfo'].update(xPosition=150,yPosition=0)
  if before=='T': b['baseInfo'].update(xPosition=280,yPosition=0)
  if before=='Q': b['baseInfo']['visibilityType']='IN_GAME'
 for b in buttons:
  if b['baseInfo']['visibilityType']=='IN_MENU': b['baseInfo']['visibilityType']='ALWAYS'
 return p
for rocker,id in [(True,'4d41504c'),(False,'4d415044')]: (asset/(id+'.json')).write_text(json.dumps(preset(rocker,id),ensure_ascii=False,indent=2)+'\n')
p=preset(True,'00000000');(asset/'00000000.json').write_text(json.dumps(p,ensure_ascii=False,indent=2)+'\n')
# App identity differs while Java namespaces stay stable for the native bindings.
f=root/'FCL/build.gradle.kts';s=f.read_text().replace('applicationId = "com.tungsten.fcl"','applicationId = "io.maplecraft.launcher"').replace('versionCode = 1346','versionCode = 1').replace('versionName = "1.3.4.6"','versionName = "0.1.0-maple"')
s=s.replace('signingConfig = signingConfigs.getByName("FCLDebugKey")','signingConfig = signingConfigs.getByName("debug")').replace('applicationIdSuffix = ".debug"','applicationIdSuffix = ".preview"').replace('"com.tungsten.fcl.debug.provider"','"io.maplecraft.launcher.preview.provider"')
s=s.replace('ndkVersion = "27.0.12077973"','ndkVersion = "27.0.12077973"\n    defaultConfig { ndk { abiFilters += "arm64-v8a" } }')
s=s.replace('"FCL-${variant.buildType}-${project.android.defaultConfig.versionName}-${abi}.apk"','"MapleJava-${variant.buildType}-${project.android.defaultConfig.versionName}-${abi}.apk"');f.write_text(s)
f=root/'FCL/src/main/res/values/strings.xml';s=f.read_text().replace('>Fold Craft Launcher</string>','>枫叶 Java 启动器</string>',1);f.write_text(s)
f=root/'FCL/src/main/java/com/tungsten/fclauncher/utils/FCLPath.java';f.write_text(f.read_text().replace('"/FCL/', '"/MapleJava/'))
f=root/'FCL/src/main/AndroidManifest.xml';s=f.read_text();block='''        <activity android:name="com.maplecraft.MapleHomeActivity" android:exported="true">
            <intent-filter><action android:name="android.intent.action.MAIN" /><category android:name="android.intent.category.LAUNCHER" /></intent-filter>
        </activity>
''';s=s.replace('        <activity\n            android:name=".activity.SplashActivity"',block+'        <activity\n            android:name=".activity.SplashActivity"',1)
old='''            <intent-filter>
                <action android:name="android.intent.action.MAIN" />

                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>''';assert old in s;s=s.replace(old,'',1);f.write_text(s)
f=root/'FCL/src/main/java/com/tungsten/fcl/activity/SplashActivity.kt';s=f.read_text().replace('                Controllers.init()','                com.maplecraft.MapleIntegration.installPresets(this@SplashActivity)\n                Controllers.init()',1);needle='''                if (System.currentTimeMillis()''';assert needle in s;s=s.replace(needle,'                com.maplecraft.MapleIntegration.apply(this@SplashActivity)\n'+needle,1);s=s.replace('handleModpack(Intent(this@SplashActivity, MainActivity::class.java))','handleModpack(Intent(this@SplashActivity, MainActivity::class.java).putExtra("maple_page", intent.getIntExtra("maple_page", 0)))');f.write_text(s)
f=root/'FCL/src/main/java/com/tungsten/fcl/activity/MainActivity.kt';s=f.read_text().replace('                uiManager.init()','                uiManager.init()\n                uiLayout.post {\n                    val requested = intent.getIntExtra("maple_page", 0)\n                    if (requested in 1..7) uiManager.switchUI(uiManager.getUI(requested))\n                }',1);f.write_text(s)
f=root/'FCL/src/main/java/com/tungsten/fcl/game/OAuthServer.java';s=f.read_text();old='return FCLApp.getAppContext().getString(R.string.oauth_api_key);';new='''String configured = FCLApp.getAppContext().getSharedPreferences(com.maplecraft.MapleIntegration.PREFS, android.content.Context.MODE_PRIVATE).getString("oauth_client_id", "");
            return configured.isEmpty() ? FCLApp.getAppContext().getString(R.string.oauth_api_key) : configured;''';assert old in s;s=s.replace(old,new);f.write_text(s)
print('Applied Maple identity, touch presets, hub navigation, isolated storage and explicit OAuth configuration.')
