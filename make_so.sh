#!/bin/bash

VERSION=$(cat version)

echo "Preparing version $VERSION"

compile () {
    ARCH=$1
    OS=$2
    CC=${3:-"gcc -static-libgcc"}
    HOST="gcc-$ARCH-$OS"
    echo "Compiling for $ARCH/$OS on $HOST"
    INSTALL=target/classes/$OS/$ARCH
    rsync -r --delete jni $HOST:
    rsync -r --delete src/main/native $HOST:
    rsync ./libzstd-jni.so.map $HOST:
    # fall-back to scp if rsync fails
    if [[ $? != "0" ]]; then
        ssh $HOST rm -rf jni native libzstd-jni.so.map
        scp -r jni $HOST:
        scp -r src/main/native $HOST:
        scp ./libzstd-jni.so.map $HOST:
    fi
    ssh $HOST 'export PATH=$HOME/bin:$PATH; '$CC' -Wl,--version-script=./libzstd-jni.so.map -Wl,-Bsymbolic -Wl,-z,relro,-z,now -shared -flto -fPIC -O3 -DZSTD_MULTITHREAD=1 -I/usr/include -I./jni -I./native -I./native/common -std=c99 -lpthread -o libzstd-jni-'$VERSION'.so native/*.c native/common/*.c native/compress/*.c native/decompress/*.[cS] native/dictBuilder/*.c'
    mkdir -p $INSTALL
    scp $HOST:libzstd-jni-$VERSION.so $INSTALL
    echo "Done $OS/$ARCH"
}

compile_aix() {
    ARCH=$1
    OS=$2
    CC=${3:-"gcc -static-libgcc"}
    HOST="gcc-$ARCH-$OS"
    echo "Compiling for $ARCH/$OS on $HOST"
    INSTALL=target/classes/$OS/$ARCH
    rsync -r --delete --rsync-path=/opt/freeware/bin/rsync jni $HOST:
    rsync -r --delete --rsync-path=/opt/freeware/bin/rsync src/main/native $HOST:
    # fall-back to scp if rsync fails
    if [[ $? != "0" ]]; then
        ssh $HOST rm -rf jni native
        scp -r jni $HOST:
        scp -r src/main/native $HOST:
    fi
    ssh $HOST 'export PATH=$HOME/bin:/opt/freeware/bin:$PATH; '$CC' -maix64 -shared -fPIC -O3 -DZSTD_MULTITHREAD=1 -I/usr/include -I./jni -I./native -I./native/common -std=c99 -lpthread -o libzstd-jni-'$VERSION'.so native/*.c native/common/*.c native/compress/*.c native/decompress/*.c native/dictBuilder/*.c'
    mkdir -p $INSTALL
    scp $HOST:libzstd-jni-$VERSION.so $INSTALL
    echo "Done $OS/$ARCH"
}


compile amd64   linux &
compile ppc64   linux &
compile ppc64le linux &
compile aarch64 linux &
#compile mips64  linux
compile loongarch64  linux &
compile amd64   freebsd "cc" &
compile i386    freebsd "cc -m32 -march=i486 -mfancy-math-387" &
compile_aix ppc64 aix &

wait $(jobs -p)
