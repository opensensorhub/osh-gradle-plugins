# OSH Gradle Plugins

Project containing common build files for osh projects, as well as a plugin containing common build tasks

## Usage instructions

### Common Build Files

Include this repository as a git submodule, and use 
```
apply from: 'path_to_submodules/osh-gradle-plugins/common/common.gradle'
apply from: 'path_to_submodules/osh-gradle-plugins/common/release.gradle'
```

### Plugin

If pulling in as a submodule, then use `includeBuild path_to_submodules/osh-gradle-plugins` in your `settings.gradle` and declare plugin normally:

```
plugins {
  id 'org.sensorhub.osh-plugin'
}
```
or
`apply plugin: 'org.sensorhub.osh-plugin'`

If not pulling in as a submodule, and this plugin is hosted on the gradle plugin repository, then a simple plugin declaration will suffice.
