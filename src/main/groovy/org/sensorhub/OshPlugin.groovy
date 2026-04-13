package org.sensorhub

import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project

import java.nio.file.FileSystems
import java.nio.file.Files

class OshPlugin implements Plugin<Project> {
  void apply(Project project) {
    
    project.pluginManager.apply('java')
    
    // OSGi bundle jar task
    project.tasks.register("osgi", aQute.bnd.gradle.Bundle) {
      from project.sourceSets.main.output
      archiveClassifier = 'bundle'
      bundle {
        classpath = project.sourceSets.main.compileClasspath
      }
      
      // copy embedded libs into bundle jar
      into('lib') {
        from {
          project.configurations.embedded
        }
      }
      
      // helper method to list all non-empty packages in class folder
      def getPackagesFromDir = { rootDir, packageSet ->
        rootDir.eachDirRecurse { dir ->
          //println dir
          // skip some directories
          if (dir.toString().startsWith(File.separator + 'META-INF')) {
            return;
          }
          
          // keep only packages that have java class files in them
          Files.list(dir)
            .filter { it.toString().endsWith('.class') }
            .findAny()
            .ifPresent {
              // Using File.separator in the replace calls on windows does not seem to work and messes up the creation
              // of the manifest files
              if (rootDir.relativize(dir).toString().contains('\\')) {
                packageSet.add(rootDir.relativize(dir).toString()
                  .replace('\\', '.') + '.*')
              } else {
                packageSet.add(rootDir.relativize(dir).toString()
                  .replace('/', '.') + '.*')
              }
            }
        }
      }
      
      // helper method to list all non-empty packages in jar
      def getPackagesFromJar = { jarFile, packageSet ->
        //println jarFile
        FileSystems.newFileSystem(jarFile.toPath(), ClassLoader.getSystemClassLoader()).withCloseable { fs ->
          def rootDir = fs.getPath('/')
          getPackagesFromDir(rootDir, packageSet)
        }
      }
      
      
      
      // help method to automatically find osgi activator class
      def findActivator = {
        for (def classDir : project.sourceSets.main.output.classesDirs) {
          def rootDir = classDir.toPath()
          def activatorClass = Files.walk(rootDir)
            .filter { it.toString().endsWith('Activator.class') }
            .map {
              rootDir.relativize(it).toString()
                .replace(java.io.File.separatorChar, (char) '.')
                .replaceAll('.class$', '')
            }
            .findAny()
            .orElse(null)
          if (activatorClass)
            return activatorClass
        }
      }
      
      doFirst {
        // configure bnd options before running the task
        manifest {
          //if (!attributes['Import-Package'])
          //  attributes 'Import-Package': '!java.*,!com.sun.*,!sun.*,!javax.xml.*,!org.xml.sax.*,!org.w3c.dom.*,*'
          //attributes '-noimportjava': true
          //attributes '-sources': true
          
          // ignore some common errors
          attributes '-fixupmessages': 'Classes found in the wrong directory; is:=ignore,' +
            'Unused Import-Package instructions; is:=ignore,' +
            'The default package \'.\' is not permitted by the Import-Package syntax; is:=ignore,' +
            'Unused Export-Package instructions; is:=ignore,'
          
          // disable DS annotation processing
          if (!attributes['-dsannotations'])
            attributes '-dsannotations': '!*'
          
          // auto detect bundle activator if not configured
          if (!attributes['Bundle-Activator']) {
            def activatorClass = findActivator()
            //println activatorClass
            if (activatorClass)
              attributes 'Bundle-Activator': activatorClass
          }
          
          // compute imports/exports based on gradle dependencies
          def embeddedJars = project.configurations.embedded
          def depJars = project.configurations.compileClasspath.minus(embeddedJars)
          def apiJars = project.configurations.embeddedApi
          
          // import all packages from all dependencies that are not embedded
          def importedPackages = [] as Set
          depJars.each {
            getPackagesFromJar(it, importedPackages)
          }
          //println importedPackages
          if (!attributes['Import-Package'])
            attributes 'Import-Package': importedPackages.join(',')
          
          // export packages in API dependencies and in this project
          def exportedPackages = [] as Set
          project.sourceSets.main.output.classesDirs.each {
            getPackagesFromDir(it.toPath(), exportedPackages)
          }
          apiJars.each {
            getPackagesFromJar(it, exportedPackages)
          }
          //println exportedPackages
          if (!attributes['-exportcontents'])
            attributes '-exportcontents': exportedPackages.join(',')
          
          /*// add all dependencies that are not embedded to Require-Bundle
          attributes 'Import-Package': '!*'
          def embeddedDeps = project.configurations.embedded.allDependencies
          def apiDeps = project.configurations.api.allDependencies.minus(embeddedDeps)
          def implDeps = project.configurations.implementation.allDependencies.minus(apiDeps).minus(embeddedDeps)
          def requiredBundles = ''
          apiDeps.each {
            if (!requiredBundles.isEmpty()) requiredBundles += ','
            requiredBundles += it.group + '.' + it.name + ';bundle-version:="' + it.version + '";visibility:=reexport'
          }
          implDeps.each {
            if (!requiredBundles.isEmpty()) requiredBundles += ','
            requiredBundles += it.group + '.' + it.name + ';bundle-version:="' + it.version + '"'
          }
          attributes 'Require-Bundle': requiredBundles*/
          
          /*// add embedded jars to OSGi classpath
          // only add jars that were not substituted with newer version by gradle
          def classpath = '.'
          def embeddedJars = ''
          def runtimeDeps = project.configurations.runtimeClasspath.collect { it.name };
          project.configurations.embedded.each {
            if (runtimeDeps.contains(it.name)) {
              embeddedJars += 'lib/' + it.name + '=' + it.name + ';lib:=true,'
            }
          }
          attributes '-includeresource': embeddedJars*/
          
          // add embedded jars to OSGi classpath
          // we do it like this so imports are not computed for these
          def classpath = '.'
          def embeddedClasspath = ''
          def runtimeDeps = project.configurations.runtimeClasspath.collect { it.name }
          project.configurations.embedded.each {
            if (runtimeDeps.contains(it.name)) {
              embeddedClasspath += 'lib/' + it.name + ','
            }
          }
          attributes 'Bundle-ClassPath': embeddedClasspath + '.'
          
          // auto-generate Bundle-NativeCode header if native libs are placed in
          // the lib/native resource folder with the proper directory structure
          def resourcesFolder = new File(project.projectDir, '/src/main/resources')
          def nativeFolder = new File(resourcesFolder, '/lib/native')
          if (nativeFolder.exists()) {
            def currentPlatform = ''
            def nativePaths = ''
            fileTree(dir: nativeFolder).files.each {
              def path = resourcesFolder.toPath().relativize(it.toPath())
              if (path.nameCount != 5) {
                throw new GradleException("Invalid native library path in resource folder: " + path +
                  ". Path must be of the form 'lib/native/{osname}/{arch}/{libname}.{ext}'")
              }
              
              // lib paths must be grouped by platform (os and processor)
              def osname = path.getName(2)
              def proc = path.getName(3)
              def platform = 'osname=' + osname + '; processor=' + proc
              if (platform != currentPlatform) {
                nativePaths = platform + (nativePaths.isEmpty() ? '' : ', ' + nativePaths)
                currentPlatform = platform;
              }
              
              nativePaths = path.toString().replace('\\', '/') + '; ' + nativePaths
            }
            
            attributes 'Bundle-NativeCode': nativePaths
          }
        }
      }
    }
    
  }
}