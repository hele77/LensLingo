#!/bin/sh

#
# Copyright 2015 the original author or authors.
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#      https://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#

##############################################################################
#
#   Gradle Startup Script for Unix
#
##############################################################################

# Attempt to set APP_HOME
# Resolve links: $0 may be a link
PRG="$0"
# Need this for relative symlinks.
while [ -h "$PRG" ] ; do
    ls=`ls -ld "$PRG"`
    link=`expr "$ls" : '.*-> \(.*\)$'`
    if expr "$link" : '/.*' > /dev/null; then
        PRG="$link"
    else
        PRG=`dirname "$PRG"`"/$link"
    fi
done
SAVED="`pwd`"
cd "`dirname \"$PRG\"`/" >/dev/null
APP_HOME="`pwd -P`"
cd "$SAVED" >/dev/null

APP_NAME="Gradle"
APP_BASE_NAME=`basename "$0"`

# Add default JVM options here. You can also use JAVA_OPTS and GRADLE_OPTS to pass JVM options to this script.
DEFAULT_JVM_OPTS="-Xmx64m -Xms64m"

# Use the maximum available from all locales as default
# shellcheck disable=SC3043
export LANG=en_US.UTF-8

# Alternatively, set the LANG variable to "en_US.UTF-8"
# export LANG=en_US.UTF-8

# Please follow https://github.com/gradle/gradle/issues/17691
# to get more detail about Gradle CLI/daemon compatibility.
#

# For Cygwin or MSYS2, switch paths to Windows format before running java
if [ "${CYGWIN}" = "true" ] || [ "${MSYS2}" = "true" ]; then
    APP_HOME=`cygpath --path --mixed "$APP_HOME"`
    CLASSPATH=`cygpath --path --mixed "$APP_HOME/gradle/wrapper/gradle-wrapper.jar"`

    JAVA_HOME=`cygpath --path --mixed "$JAVA_HOME"`
    JAVA_EXE="$JAVA_HOME/bin/java.exe"

    # We build the full Java command
    JAVA_OPTS="-Dfile.encoding=UTF-8 -P"$CLASSPATH" org.gradle.wrapper.GradleWrapperMain "$@""
else
    # Use tar to extract the wrapper jar if it doesn't exist
    if [ ! -e "$APP_HOME/gradle/wrapper/gradle-wrapper.jar" ]; then
        echo "Downloading https://services.gradle.org/distributions/gradle-8.5-bin.zip to $APP_HOME/gradle/wrapper/gradle-wrapper.jar"
        mkdir -p "$APP_HOME/gradle/wrapper"
        curl -L -o "$APP_HOME/gradle/wrapper/gradle-wrapper.jar" "https://github.com/gradle/gradle/raw/v8.5.0/gradle/wrapper/gradle-wrapper.jar"
    fi

    CLASSPATH="$APP_HOME/gradle/wrapper/gradle-wrapper.jar"
    JAVA_OPTS="-Dfile.encoding=UTF-8 -classpath \"$CLASSPATH\" org.gradle.wrapper.GradleWrapperMain \"$@\""
fi

# Execute Gradle
exec "$JAVA_HOME/bin/java" $DEFAULT_JVM_OPTS -Dfile.encoding=UTF-8 -classpath "$CLASSPATH" org.gradle.wrapper.GradleWrapperMain "$@"
