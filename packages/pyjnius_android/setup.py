from setuptools import setup

setup(
    name="pyjnius-android",
    version="1.0.0",
    packages=["flutter"],
    package_data={
        "flutter": [
            "pyjnius_android/pubspec.yaml",
            "pyjnius_android/lib/pyjnius_android.dart",
            "pyjnius_android/android/build.gradle",
            "pyjnius_android/android/consumer-rules.pro",
            "pyjnius_android/android/src/main/AndroidManifest.xml",
            "pyjnius_android/android/src/main/java/org/jnius/NativeInvocationHandler.java",
            "pyjnius_android/android/src/main/java/org/jnius/WifiScanBridge.java",
        ],
    },
)
