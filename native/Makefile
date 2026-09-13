CC ?= gcc
CFLAGS ?= -shared -fPIC -O3 -Wall -Wextra
JAVA_HOME ?= /home/kaity/.local/share/jdks/jdk-25.0.4.1+1

INCLUDES = -I$(JAVA_HOME)/include -I$(JAVA_HOME)/include/linux

TARGET = build/librespect_guard.so
SRC = src/respect_guard.c

all: $(TARGET)

$(TARGET): $(SRC)
	@mkdir -p build
	$(CC) $(CFLAGS) $(INCLUDES) -o $@ $(SRC) -lpthread -ldl

clean:
	rm -rf build

.PHONY: all clean
