/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 *
 * Thermal HAL of the TB-X605F for both kernels. The Lenovo library only knows
 * the zone names of the 3.18 kernel. The 4.19 kernel has the same sensors with
 * other names, and all its values are in millidegrees.
 */

#define LOG_TAG "thermal.msm8953"

#include <dirent.h>
#include <errno.h>
#include <float.h>
#include <inttypes.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include <hardware/hardware.h>
#include <hardware/thermal.h>
#include <log/log.h>

#ifndef SYSFS_ROOT
#define SYSFS_ROOT ""
#endif
#define THERMAL_DIR SYSFS_ROOT "/sys/class/thermal"
#define CPU_ONLINE SYSFS_ROOT "/sys/devices/system/cpu/cpu%d/online"
#define PROC_STAT SYSFS_ROOT "/proc/stat"

#define ARRAY_SIZE(a) (sizeof(a) / sizeof((a)[0]))
#define CPU_COUNT 8

struct zone {
    const char *type; /* content of thermal_zoneN/type */
    float scale;      /* from the raw value to degrees Celsius */
};

struct sensor {
    enum temperature_type type;
    const char *name;
    struct zone zones[2]; /* 3.18 kernel, 4.19 kernel */
};

static const struct sensor sensors[] = {
    { DEVICE_TEMPERATURE_CPU, "CPU0", { { "tsens_tz_sensor9", 0.1f }, { "apc0-cpu0-usr", 0.001f } } },
    { DEVICE_TEMPERATURE_CPU, "CPU1", { { "tsens_tz_sensor10", 0.1f }, { "apc0-cpu1-usr", 0.001f } } },
    { DEVICE_TEMPERATURE_CPU, "CPU2", { { "tsens_tz_sensor11", 0.1f }, { "apc0-cpu2-usr", 0.001f } } },
    { DEVICE_TEMPERATURE_CPU, "CPU3", { { "tsens_tz_sensor12", 0.1f }, { "apc0-cpu3-usr", 0.001f } } },
    { DEVICE_TEMPERATURE_CPU, "CPU4", { { "tsens_tz_sensor4", 0.1f }, { "apc1-cpu0-usr", 0.001f } } },
    { DEVICE_TEMPERATURE_CPU, "CPU5", { { "tsens_tz_sensor5", 0.1f }, { "apc1-cpu1-usr", 0.001f } } },
    { DEVICE_TEMPERATURE_CPU, "CPU6", { { "tsens_tz_sensor6", 0.1f }, { "apc1-cpu2-usr", 0.001f } } },
    { DEVICE_TEMPERATURE_CPU, "CPU7", { { "tsens_tz_sensor7", 0.1f }, { "apc1-cpu3-usr", 0.001f } } },
    { DEVICE_TEMPERATURE_GPU, "GPU", { { "tsens_tz_sensor15", 0.1f }, { "gpu1-usr", 0.001f } } },
    { DEVICE_TEMPERATURE_BATTERY, "battery", { { "battery", 0.001f }, { "battery", 0.001f } } },
    { DEVICE_TEMPERATURE_SKIN, "skin", { { "xo_therm", 1.0f }, { "xo-therm-adc", 0.001f } } },
};

static const char *const cpu_names[CPU_COUNT] = {
    "CPU0", "CPU1", "CPU2", "CPU3", "CPU4", "CPU5", "CPU6", "CPU7",
};

static int read_line(const char *path, char *buf, size_t size)
{
    FILE *f = fopen(path, "re");
    char *line;

    if (!f)
        return -errno;
    line = fgets(buf, size, f);
    fclose(f);
    if (!line)
        return -EIO;
    buf[strcspn(buf, "\n")] = '\0';
    return 0;
}

/* Fill the value of each sensor that a zone of this kernel gives. */
static int read_zones(temperature_t *list, size_t size)
{
    DIR *dir = opendir(THERMAL_DIR);
    struct dirent *entry;
    char path[384], buf[64];

    if (!dir) {
        int err = errno;
        ALOGE("%s: %s", THERMAL_DIR, strerror(err));
        return -err;
    }

    while ((entry = readdir(dir))) {
        if (strncmp(entry->d_name, "thermal_zone", strlen("thermal_zone")))
            continue;
        snprintf(path, sizeof(path), THERMAL_DIR "/%s/type", entry->d_name);
        if (read_line(path, buf, sizeof(buf)))
            continue;

        for (size_t i = 0; i < size; i++) {
            const struct zone *zone = NULL;
            char *end;
            long raw;

            for (size_t j = 0; j < ARRAY_SIZE(sensors[i].zones); j++) {
                if (!strcmp(buf, sensors[i].zones[j].type)) {
                    zone = &sensors[i].zones[j];
                    break;
                }
            }
            if (!zone)
                continue;

            snprintf(path, sizeof(path), THERMAL_DIR "/%s/temp", entry->d_name);
            if (!read_line(path, buf, sizeof(buf))) {
                raw = strtol(buf, &end, 10);
                if (end != buf)
                    list[i].current_value = raw * zone->scale;
            }
            break;
        }
    }
    closedir(dir);
    return 0;
}

static ssize_t get_temperatures(thermal_module_t *module __unused, temperature_t *list, size_t size)
{
    int ret;

    if (!list)
        return ARRAY_SIZE(sensors);
    if (size > ARRAY_SIZE(sensors))
        size = ARRAY_SIZE(sensors);

    for (size_t i = 0; i < size; i++) {
        list[i] = (temperature_t) {
            .type = sensors[i].type,
            .name = sensors[i].name,
            .current_value = UNKNOWN_TEMPERATURE,
            .throttling_threshold = UNKNOWN_TEMPERATURE,
            .shutdown_threshold = UNKNOWN_TEMPERATURE,
            .vr_throttling_threshold = UNKNOWN_TEMPERATURE,
        };
    }
    ret = read_zones(list, size);
    return ret ? ret : (ssize_t)size;
}

static ssize_t get_cpu_usages(thermal_module_t *module __unused, cpu_usage_t *list)
{
    char line[256], path[128], buf[8];
    FILE *f;

    if (!list)
        return CPU_COUNT;

    for (int i = 0; i < CPU_COUNT; i++) {
        snprintf(path, sizeof(path), CPU_ONLINE, i);
        list[i] = (cpu_usage_t) {
            .name = cpu_names[i],
            .is_online = !read_line(path, buf, sizeof(buf)) && buf[0] == '1',
        };
    }

    f = fopen(PROC_STAT, "re");
    if (!f) {
        int err = errno;
        ALOGE("%s: %s", PROC_STAT, strerror(err));
        return -err;
    }
    while (fgets(line, sizeof(line), f)) {
        uint64_t user, nice, system, idle;
        int cpu;

        /* An offline CPU has no line: its counters stay at 0. */
        if (sscanf(line, "cpu%d %" SCNu64 " %" SCNu64 " %" SCNu64 " %" SCNu64,
                   &cpu, &user, &nice, &system, &idle) != 5 || cpu < 0 || cpu >= CPU_COUNT)
            continue;
        list[cpu].active = user + nice + system;
        list[cpu].total = list[cpu].active + idle;
    }
    fclose(f);
    return CPU_COUNT;
}

/* No fan on this tablet. */
static ssize_t get_cooling_devices(thermal_module_t *module __unused, cooling_device_t *list __unused,
                                   size_t size __unused)
{
    return 0;
}

static struct hw_module_methods_t thermal_module_methods = {
    .open = NULL,
};

thermal_module_t HAL_MODULE_INFO_SYM = {
    .common = {
        .tag = HARDWARE_MODULE_TAG,
        .module_api_version = THERMAL_HARDWARE_MODULE_API_VERSION_0_1,
        .hal_api_version = HARDWARE_HAL_API_VERSION,
        .id = THERMAL_HARDWARE_MODULE_ID,
        .name = "TB-X605F Thermal HAL",
        .author = "The LineageOS Project",
        .methods = &thermal_module_methods,
    },
    .getTemperatures = get_temperatures,
    .getCpuUsages = get_cpu_usages,
    .getCoolingDevices = get_cooling_devices,
};
