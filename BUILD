*************************************
*  JHelioviewer Build Instructions  *
*************************************

JHelioviewer is written in Java. In order to build the whole project you need
Apache Ant.

JHelioviewer uses the git version control system in order to keep track of
revisions and releases.

The source code is hosted on GitHub:

https://github.com/Helioviewer-Project/JHelioviewer-SWHV

Build instructions
-------------------

I) Get the source code. There are two alternatives:

    - https://github.com/Helioviewer-Project/JHelioviewer-SWHV.git

   a) Get the latest trunk using git:

        1.) Install git

        2.) Choose a destination directory for the source code

        3.) Open a terminal and type:

            git clone https://github.com/Helioviewer-Project/JHelioviewer-SWHV.git ${PATH_TO_DESTINATION_DIRECTORY}

   b) Get the source code of the latest trunk from
            https://github.com/Helioviewer-Project/JHelioviewer-SWHV/archive/refs/heads/master.zip
      and extract the archive to a directory of your choice

II) Build the source code with Ant (http://ant.apache.org/)

    1.) Open a terminal and change to the directory containing the source code
        and the ant buildfile (build.xml)

    2.) The following ant targets exist:

           ant                   - builds JHelioviewer.jar and the Metal host on macOS

           ant compile           - compiles Java sources only

           ant prone             - run Error Prone static analysis tool on the source tree

           ant clean             - delete temporary build files

    3.) Java Development Kit 25 and Ant must be on PATH. Building the Metal host
        on macOS also requires the Xcode command-line tools. The FFmpeg files in
        lib/jhv use Git LFS; run git lfs pull if checkout did not download them.

    4.) Keep lib/ and resources/ beside JHelioviewer.jar. The development JAR
        loads native files and SPICE kernels directly from these directories.
        For IDE runs, include both directories as classpath roots.

        Run the development build with

        java --enable-native-access=ALL-UNNAMED -jar JHelioviewer.jar

III) Assemble the release directory and archive:

        ant -f release/build.xml

    This invokes the root build and packages its output in release/bin.
    The install4j project consumes that directory.
