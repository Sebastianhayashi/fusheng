先跑 ../../build.sh，再把 build/classes 打包成 app-classes.jar 放在這裡，
並建立 src/test/resources/com/android/tools/test_config.properties：
  android_merged_manifest=<專案>/build/AndroidManifest.xml
  android_resource_apk=<專案>/build/base.apk
  android_merged_assets=<專案>/app/src/main/assets
  android_custom_package=tw.colin.shengjing
pom.xml 裡兩個 systemPath 改成你的路徑後執行 mvn test，畫面截圖會存到 shots/。
