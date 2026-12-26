CONTIKI_PROJECT = eh-demo
all: $(CONTIKI_PROJECT)

ifndef CONTIKI
$(error Pass CONTIKI=/absolute/path/to/contiki-ng)
endif
MAKE_ROUTING = MAKE_ROUTING_RPL_CLASSIC
PLUGIN_MODE ?= 1
CFLAGS += -DEH_PLUGIN_MODE=$(PLUGIN_MODE)
include $(CONTIKI)/Makefile.include
