/* Windows 7 SP1+ IPv4 multicast diagnostics. No configuration changes. */
#define WIN32_LEAN_AND_MEAN
#define _WIN32_WINNT 0x0601
#include <winsock2.h>
#include <ws2tcpip.h>
#include <windows.h>
#include <iphlpapi.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static FILE *report;
#define LOG(...) do { printf(__VA_ARGS__); if(report) { fprintf(report, __VA_ARGS__); fflush(report); } } while(0)
static unsigned int serial;
static int status(const char *name, int rc) {
    int err = rc == SOCKET_ERROR ? WSAGetLastError() : 0;
    LOG("  %-26s %s (WSA=%d)\n", name, rc == SOCKET_ERROR ? "FAIL" : "OK", err);
    return rc != SOCKET_ERROR;
}
static int opt(SOCKET s, int level, int option, const void *value, int size, const char *label) {
    return status(label, setsockopt(s, level, option, (const char *)value, size));
}
static int query(unsigned char *buf) {
    char label[64]; int n;
    snprintf(label, sizeof(label), "edupixel-probe-%lu-%lu-%u",
             (unsigned long)GetCurrentProcessId(), (unsigned long)GetTickCount(), ++serial);
    n = (int)strlen(label);
    memset(buf, 0, 12); buf[5] = 1;
    buf[12] = (unsigned char)n; memcpy(buf+13, label, n);
    memcpy(buf+13+n, "\x05local\x00\x00\x01\x00\x01", 11);
    return 24+n;
}
static void probe(IN_ADDR ip, ULONG index, int local_bind, int send_index, int join_index) {
    DWORD yes=1, ttl=255, selected=send_index ? htonl(index) : ip.s_addr;
    struct sockaddr_in local={0}, group={0}, sender={0};
    struct ip_mreq membership;
    unsigned char payload[128], data[2048];
    int size=query(payload), bound, selected_ok, joined, timeout=0, received=0;
    SOCKET s=socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP);
    LOG("\nmode bind=%s send=%s join=%s\n", local_bind?"local-IP":"wildcard",
        send_index?"ifIndex":"IPv4", join_index?"ifIndex":"IPv4");
    if(s==INVALID_SOCKET) { LOG("  socket FAIL (WSA=%d)\n", WSAGetLastError()); return; }
    opt(s, SOL_SOCKET, SO_REUSEADDR, &yes, sizeof(yes), "SO_REUSEADDR");
    local.sin_family=AF_INET; local.sin_port=htons(5353);
    local.sin_addr.s_addr=local_bind?ip.s_addr:htonl(INADDR_ANY);
    bound=status("bind UDP/5353", bind(s,(struct sockaddr*)&local,sizeof(local)));
    selected_ok=opt(s, IPPROTO_IP, IP_MULTICAST_IF, &selected,sizeof(selected),"IP_MULTICAST_IF");
    group.sin_family=AF_INET; group.sin_port=htons(5353);
    group.sin_addr.s_addr=inet_addr("224.0.0.251");
    membership.imr_multiaddr=group.sin_addr;
    membership.imr_interface.s_addr=join_index?htonl(index):ip.s_addr;
    joined=opt(s, IPPROTO_IP, IP_ADD_MEMBERSHIP,&membership,sizeof(membership),"IP_ADD_MEMBERSHIP");
    opt(s, IPPROTO_IP, IP_MULTICAST_TTL,&ttl,sizeof(ttl),"IP_MULTICAST_TTL");
    opt(s, IPPROTO_IP, IP_MULTICAST_LOOP,&yes,sizeof(yes),"IP_MULTICAST_LOOP");
    if(bound && selected_ok && joined) {
        int sent=sendto(s,(const char*)payload,size,0,(struct sockaddr*)&group,sizeof(group));
        if(status("sendto mDNS query",sent) && sent==size) {
            DWORD start=GetTickCount();
            while(GetTickCount()-start<1500) {
                fd_set fds; struct timeval tv={0,150000};
                FD_ZERO(&fds); FD_SET(s,&fds);
                int ready=select(0,&fds,NULL,NULL,&tv);
                if(ready==SOCKET_ERROR) { status("select",ready); break; }
                if(ready==0) { timeout=1; continue; }
                int slen=sizeof(sender);
                int n=recvfrom(s,(char*)data,sizeof(data),0,(struct sockaddr*)&sender,&slen);
                if(n==SOCKET_ERROR) { status("recvfrom",n); break; }
                if(n==size && !memcmp(data,payload,size)) {
                    LOG("  local loopback             OK source=%s:%u\n", inet_ntoa(sender.sin_addr), ntohs(sender.sin_port));
                    received=1; break;
                }
            }
            if(!received) LOG("  local loopback             NOT OBSERVED%s\n",timeout?" (timeout)":"");
        }
    } else LOG("  send/receive skipped (setup failed)\n");
    if(joined) opt(s,IPPROTO_IP,IP_DROP_MEMBERSHIP,&membership,sizeof(membership),"IP_DROP_MEMBERSHIP");
    closesocket(s);
}
int main(int argc,char **argv) {
    WSADATA wsa; ULONG size=15000; DWORD rc;
    IP_ADAPTER_ADDRESSES *adapters=NULL;
    report=fopen(argc>1?argv[1]:"winsock-report.txt","w");
    if(!report) { fprintf(stderr,"Cannot write report\n"); return 2; }
    LOG("EduPixel Winsock probe (%u-bit) IPv4 UDP/5353\n",(unsigned)(8*sizeof(void*)));
    rc=WSAStartup(MAKEWORD(2,2),&wsa);
    if(rc) { LOG("WSAStartup failed: %lu\n",(unsigned long)rc); fclose(report); return 2; }
    for(int attempt=0;attempt<4;attempt++) {
        free(adapters); adapters=malloc(size);
        if(!adapters) { LOG("Out of memory\n"); WSACleanup(); fclose(report); return 2; }
        rc=GetAdaptersAddresses(AF_INET, GAA_FLAG_SKIP_ANYCAST|GAA_FLAG_SKIP_MULTICAST|GAA_FLAG_SKIP_DNS_SERVER,NULL,adapters,&size);
        if(rc!=ERROR_BUFFER_OVERFLOW) break;
    }
    if(rc!=NO_ERROR) {
        LOG("GetAdaptersAddresses failed: %lu\n",(unsigned long)rc);
        free(adapters); WSACleanup(); fclose(report); return 2;
    }
    unsigned tested=0;
    for(IP_ADAPTER_ADDRESSES *a=adapters;a;a=a->Next) {
        char name[512]="";
        if(a->FriendlyName) WideCharToMultiByte(CP_UTF8,0,a->FriendlyName,-1,name,sizeof(name),NULL,NULL);
        LOG("\nAdapter: %s ifIndex=%lu status=%u flags=0x%lx type=%lu\n",name,(unsigned long)a->IfIndex,
            (unsigned)a->OperStatus,(unsigned long)a->Flags,(unsigned long)a->IfType);
        for(IP_ADAPTER_UNICAST_ADDRESS *u=a->FirstUnicastAddress;u;u=u->Next) {
            if(!u->Address.lpSockaddr || u->Address.lpSockaddr->sa_family!=AF_INET) continue;
            IN_ADDR ip=((struct sockaddr_in*)u->Address.lpSockaddr)->sin_addr;
            LOG(" IPv4=%s DAD=%u\n",inet_ntoa(ip),(unsigned)u->DadState);
            if(a->OperStatus!=IfOperStatusUp || a->IfType==IF_TYPE_SOFTWARE_LOOPBACK ||
               (a->Flags&IP_ADAPTER_NO_MULTICAST) || u->DadState!=IpDadStatePreferred ||
               ip.s_addr==0 || !a->IfIndex || a->IfIndex>0xffffff) {
                LOG(" skipped: interface/address not eligible\n"); continue;
            }
            tested++;
            for(int local=0;local<=1;local++) {
                probe(ip,a->IfIndex,local,0,0);
                probe(ip,a->IfIndex,local,1,0);
                probe(ip,a->IfIndex,local,1,1);
            }
        }
    }
    LOG("\nTested IPv4 addresses: %u\nLocal loopback does not prove remote delivery. No settings changed.\n",tested);
    free(adapters); WSACleanup(); fclose(report); return 0;
}
