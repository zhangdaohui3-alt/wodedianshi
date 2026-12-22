          else ok=VodSourceRegistryStore.setEnabled(this,source.id,action==0);
        }else{
          int spiderIndex=index-sources.size();
          if(spiderIndex<0||spiderIndex>=spiderSites.size())continue;
          VodSpiderRegistryStore.Entry entry=spiderSites.get(spiderIndex);
          if(action==2){
            if(vodSpiderSessions!=null)vodSpiderSessions.close(entry.site);
            ok=VodSpiderRegistryStore.remove(this,entry.site.key,entry.site.api,entry.site.jar);
          }else{
            boolean enable=action==0;
            ok=VodSpiderRegistryStore.setEnabled(this,entry.site.key,entry.site.api,entry.site.jar,enable);
            if(ok&&!enable&&vodSpiderSessions!=null)vodSpiderSessions.close(entry.site);
          }
        }
        if(ok)changed++;
      }
      final int completed=changed;
      uiHandler.post(()->{
        if(isFinishing()||isDestroyed())return;
        toast("批量操作完成："+completed+"/"+selected.size()+" 条");
        refreshConfiguredVodCatalogueIfVisible();
        manageVodSources();
      });
    });
  }

  private void showVodSpiderActions(VodSpiderRegistryStore.Entry entry){
    if(entry==null||entry.site==null)return;
    String[] actions={entry.enabled?"停用此 Spider":"启用此 Spider",
        "立即运行并检查目录","删除此 Spider","取消"};
    String warning="Java/JAR Spider 会在本应用进程内执行，可能访问网络和本机数据。"
        +"启用后直接运行，不再要求逐源授权；只导入你信任的 JAR。JS 运行时仍在接入中。";
    new AlertDialog.Builder(this).setTitle(entry.site.name)
        .setMessage(warning)
        .setItems(actions,(dialog,which)->{
          if(which==3)return;
          if(which==0){
            worker.execute(()->{
              boolean enable=!entry.enabled;
              boolean changed=VodSpiderRegistryStore.setEnabled(this,entry.site.key,entry.site.api,entry.site.jar,enable);
              if(!enable&&vodSpiderSessions!=null)vodSpiderSessions.close(entry.site);
              uiHandler.post(()->{
                if(isFinishing()||isDestroyed())return;
                toast(changed?(enable?"Spider配置已启用":"Spider已停用"):"Spider操作未成功");
                manageVodSources();
              });
            });
            return;
          }
          if(which==2){
            worker.execute(()->{
              if(vodSpiderSessions!=null)vodSpiderSessions.close(entry.site);
              boolean removed=VodSpiderRegistryStore.remove(this,entry.site.key,entry.site.api,entry.site.jar);
              uiHandler.post(()->{
                if(isFinishing()||isDestroyed())return;
                toast(removed?"Spider配置已删除":"Spider删除未成功");
                manageVodSources();
              });
            });
            return;
          }
          worker.execute(()->{
            String resultText=null;
            String failure=null;
            try{
              if(!entry.enabled&&!VodSpiderRegistryStore.setEnabled(this,entry.site.key,entry.site.api,entry.site.jar,true))
                throw new IOException("无法启用 Spider 配置");
              if(vodSpiderSessions==null)throw new IOException("Spider 运行时尚未初始化");
              VodSpiderRuntime runtime=vodSpiderSessions.open(entry.site);
              String home=runtime.homeContent(true);
              int categoryCount=VodSpiderCatalogueParser.parseCategories(home).size();
              int videoCount=0;
              try{videoCount=VodSpiderCatalogueParser.parseItems(runtime.homeVideoContent()).size();}
              catch(Exception ignored){}
              resultText="Spider 已运行：分类 "+categoryCount+" 个，首页影片 "+videoCount+" 部。";
            }catch(Exception error){
              failure=error.getMessage()==null?error.getClass().getSimpleName():error.getMessage();
            }
            final String completed=resultText;
            final String failed=failure;
            uiHandler.post(()->{
              if(isFinishing()||isDestroyed())return;
              if(completed!=null){toast(completed);refreshConfiguredVodCatalogueIfVisible();}
              else toast("Spider运行失败："+failed);
              manageVodSources();
            });
          });
        }).show();
  }

  private void startManualVodGitHubSearch(){