#pragma once
#include <vulkan/vulkan.h>
#include <dlfcn.h>
#include <stdbool.h>
#include <stdlib.h>
#include <string.h>
/* Unknown GPUs default to the system driver. */
static bool bundled_turnip_gpu(const char *vendor, const char *renderer) {
    if (!vendor || !renderer || !strstr(vendor, "Qualcomm") || !strstr(renderer, "Adreno")) return false;
    const char *p = strstr(renderer, "Adreno") + 6;
    while (*p && (*p < '0' || *p > '9')) ++p;
    switch (atoi(p)) {
        case 610: case 615: case 616: case 618: case 619: case 620:
        case 630: case 640: case 650: case 660: case 680: return true;
        default: return false;
    }
}
/* dlopen success does not mean a usable Vulkan driver. Probe graphics device creation. */
static bool vulkan_loader_usable(void *loader) {
    PFN_vkGetInstanceProcAddr get = (PFN_vkGetInstanceProcAddr)dlsym(loader, "vkGetInstanceProcAddr");
    if (!get) return false;
    PFN_vkCreateInstance create = (PFN_vkCreateInstance)get(NULL, "vkCreateInstance");
    if (!create) return false;
    VkApplicationInfo app = {.sType=VK_STRUCTURE_TYPE_APPLICATION_INFO, .apiVersion=VK_API_VERSION_1_1};
    VkInstanceCreateInfo ci = {.sType=VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO, .pApplicationInfo=&app};
    VkInstance instance = VK_NULL_HANDLE;
    if (create(&ci, NULL, &instance) != VK_SUCCESS) return false;
    PFN_vkDestroyInstance destroy = (PFN_vkDestroyInstance)get(instance, "vkDestroyInstance");
    PFN_vkEnumeratePhysicalDevices enumerate = (PFN_vkEnumeratePhysicalDevices)get(instance, "vkEnumeratePhysicalDevices");
    PFN_vkGetPhysicalDeviceQueueFamilyProperties queues = (PFN_vkGetPhysicalDeviceQueueFamilyProperties)get(instance, "vkGetPhysicalDeviceQueueFamilyProperties");
    PFN_vkCreateDevice createDevice = (PFN_vkCreateDevice)get(instance, "vkCreateDevice");
    PFN_vkGetDeviceProcAddr getDevice = (PFN_vkGetDeviceProcAddr)get(instance, "vkGetDeviceProcAddr");
    bool ok=false;
    uint32_t count=0;
    if (destroy && enumerate && queues && createDevice && getDevice && enumerate(instance,&count,NULL)==VK_SUCCESS && count>0 && count<=64) {
        VkPhysicalDevice devices[64];
        if (enumerate(instance,&count,devices)==VK_SUCCESS) for(uint32_t i=0;i<count && !ok;i++) {
            uint32_t qcount=0;queues(devices[i],&qcount,NULL);
            if (!qcount || qcount>256) continue;
            VkQueueFamilyProperties props[256];queues(devices[i],&qcount,props);
            for(uint32_t q=0;q<qcount;q++) if(props[q].queueCount && (props[q].queueFlags & VK_QUEUE_GRAPHICS_BIT)) {
                float priority=1.0f;
                VkDeviceQueueCreateInfo qi={.sType=VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO,.queueFamilyIndex=q,.queueCount=1,.pQueuePriorities=&priority};
                VkDeviceCreateInfo di={.sType=VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO,.queueCreateInfoCount=1,.pQueueCreateInfos=&qi};
                VkDevice device=VK_NULL_HANDLE;
                if(createDevice(devices[i],&di,NULL,&device)==VK_SUCCESS) {
                    PFN_vkDestroyDevice dd=(PFN_vkDestroyDevice)getDevice(device,"vkDestroyDevice");
                    if(dd){dd(device,NULL);ok=true;}
                }
                break;
            }
        }
    }
    if(destroy) destroy(instance,NULL);
    return ok;
}
